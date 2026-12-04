import argparse
import hashlib
import struct
from pathlib import Path

SDK_HASHES = {
    1: "2c202ae36003c2ceaba85bba6560d98f6a56c1559c50cc72d6e3499f9495294a",
    2: "a2aa4e17470c355da6172333859a1a38445ee77b0fa5cf263e934ae00bce4030",
}

ORIGINAL_EXTENSION_COUNT = 39
EXTRA_EXTENSIONS = (b"iso", b"aac", b"ape", b"flac", b"m4a", b"mp3", b"mpeg", b"ogg")

FORMATS = {
    1: {
        "word": "<I",
        "program": "<IIIIIIII",
        "symbol": "<IIIBBH",
        "section": "<IIIIIIIIII",
        "dynamic": "<iI",
        "relocation": "<II",
        "table_reference": 0x37A1DC,
        "relocation_section": ".rel.dyn",
        "relocation_tags": (17, 18),
        "relative": 23,
        "compare": (0x199A02, b"\x9c\x2e", 0xFF, 0),
    },
    2: {
        "word": "<Q",
        "program": "<IIQQQQQQ",
        "symbol": "<IBBHQQ",
        "section": "<IIQQQQIIQQ",
        "dynamic": "<qQ",
        "relocation": "<QQQ",
        "table_reference": 0x559140,
        "relocation_section": ".rela.dyn",
        "relocation_tags": (7, 8),
        "relative": 1027,
        "compare": (0x23B910, b"\x9f\xe2\x04\xf1", 0xFFF, 10),
    },
}

VIDEO_TABLE_SYMBOL = "_ZN10HttpDecode13msc_videoMIMEE"


def read_string(data, start):
    return data[start:data.index(0, start)].decode("ascii")


def find_video_table_symbol(data, symbol_layout, symbol_section, strings_offset):
    start = symbol_section[4]
    for offset in range(start, start + symbol_section[5], symbol_section[9]):
        symbol = list(struct.unpack_from(symbol_layout, data, offset))
        if read_string(data, strings_offset + symbol[0]) == VIDEO_TABLE_SYMBOL:
            return offset, symbol
    raise ValueError("Video extension table symbol was not found")


def file_offset_for_address(load_regions, address):
    for virtual_address, file_offset, file_size in load_regions:
        delta = address - virtual_address
        if 0 <= delta < file_size:
            return file_offset + delta
    raise ValueError("Target address is not file-backed")


def relocate_video_table(data, spec, relocation_section, load_regions, old_table, new_table):
    table_address, table_size = old_table
    new_address, extension_addresses = new_table
    entry = struct.Struct(spec["relocation"])
    word = struct.Struct(spec["word"])
    start = relocation_section[4]
    end = start + relocation_section[5]
    table_slots = set()
    found_reference = False
    for offset in range(start, end, entry.size):
        record = list(entry.unpack_from(data, offset))
        address, kind = record[:2]
        if table_address <= address < table_address + table_size:
            slot = address - table_address
            if kind != spec["relative"] or slot in table_slots:
                raise ValueError("Expected a unique relative relocation for each video extension")
            table_slots.add(slot)
            record[0] = new_address + slot
        elif address == spec["table_reference"]:
            if kind != spec["relative"] or found_reference:
                raise ValueError("Expected a single relative reference to the video extension table")
            if word.size == 8:
                if record[2] != table_address:
                    raise ValueError("Unexpected table reference addend")
                record[2] = new_address
            else:
                reference_offset = file_offset_for_address(load_regions, address)
                if word.unpack_from(data, reference_offset)[0] != table_address:
                    raise ValueError("Unexpected table reference addend")
                word.pack_into(data, reference_offset, new_address)
            found_reference = True
        else:
            continue
        entry.pack_into(data, offset, *record)
    if table_slots != set(range(0, table_size, word.size)) or not found_reference:
        raise ValueError("Original video table relocations were incomplete")

    relocations = data[start:end]
    for index, target in enumerate(extension_addresses):
        location = new_address + table_size + index * word.size
        if word.size == 8:
            relocations.extend(entry.pack(location, spec["relative"], target))
        else:
            relocations.extend(entry.pack(location, spec["relative"]))
    return relocations


def update_relocation_tags(data, dynamic_section, spec, new_address, new_size):
    tags = dict(zip(spec["relocation_tags"], (new_address, new_size)))
    start = dynamic_section[4]
    for offset in range(start, start + dynamic_section[5], dynamic_section[9]):
        tag, _ = struct.unpack_from(spec["dynamic"], data, offset)
        if tag in tags:
            struct.pack_into(spec["dynamic"], data, offset, tag, tags.pop(tag))
    if tags:
        raise ValueError("Expected dynamic relocation tags were not found")


def append_extensions(table, table_address, word):
    media = table + bytes(word.size * len(EXTRA_EXTENSIONS))
    table_size = len(media)
    addresses = []
    for index, extension in enumerate(EXTRA_EXTENSIONS):
        address = table_address + len(media)
        addresses.append(address)
        if word.size == 4:
            word.pack_into(media, len(table) + index * word.size, address)
        media.extend(extension + b"\0")
    media.extend(bytes(-len(media) % word.size))
    return media, table_size, addresses


def add_video_extensions(data, fmt):
    spec = FORMATS[fmt]
    word_format = spec["word"]
    word_size = struct.calcsize(word_format)
    program_layout = spec["program"]
    section_layout = spec["section"]
    phoff, shoff = struct.unpack_from("<QQ" if fmt == 2 else "<II", data, 32 if fmt == 2 else 28)
    _, phsize, phcount, shsize, shcount, shstr = struct.unpack_from("<HHHHHH", data, 52 if fmt == 2 else 40)
    programs = [list(struct.unpack_from(program_layout, data, phoff + i * phsize)) for i in range(phcount)]
    sections = [list(struct.unpack_from(section_layout, data, shoff + i * shsize)) for i in range(shcount)]
    names_offset = sections[shstr][4]
    shnames = {read_string(data, names_offset + section[0]): i for i, section in enumerate(sections)}
    section_index = shnames[spec["relocation_section"]]

    offset_index, virtual_index, file_size_index, memory_size_index = (2, 3, 5, 6) if fmt == 2 else (1, 2, 4, 5)
    load_segments = [(i, program) for i, program in enumerate(programs) if program[0] == 1]
    program_index, program = max(load_segments, key=lambda item: item[1][virtual_index])
    load_regions = [(p[virtual_index], p[offset_index], p[file_size_index]) for _, p in load_segments]
    segment_offset, segment_address = program[offset_index], program[virtual_index]
    tail_start = segment_offset + program[file_size_index]
    relocation_section = sections[section_index]
    dynamic = sections[shnames[".dynamic"]]
    symbol_section = sections[shnames[".dynsym"]]
    symbols = sections[symbol_section[6]][4]
    data_section = sections[shnames[".data"]]

    symbol_layout = spec["symbol"]
    symbol_offset, symbol = find_video_table_symbol(data, symbol_layout, symbol_section, symbols)
    addr_index, size_index = (4, 5) if fmt == 2 else (1, 2)
    table_address = symbol[addr_index]
    old_size = symbol[size_index]
    if old_size != ORIGINAL_EXTENSION_COUNT * word_size:
        raise ValueError("Unexpected original video extension table")
    table_offset = data_section[4] + table_address - data_section[3]

    mapped_start = (segment_offset + program[memory_size_index] + 15) & ~15
    new_table_address = segment_address + mapped_start - segment_offset
    table = data[table_offset:table_offset + old_size]
    media, table_size, addresses = append_extensions(table, new_table_address, struct.Struct(word_format))
    relocations = relocate_video_table(
        data, spec, relocation_section, load_regions, (table_address, old_size), (new_table_address, addresses)
    )
    symbol[3 if fmt == 2 else 5] = shcount
    symbol[addr_index] = new_table_address
    symbol[size_index] = table_size
    struct.pack_into(symbol_layout, data, symbol_offset, *symbol)

    relocation_start = mapped_start + len(media)
    new_address = new_table_address + len(media)
    updated_size = relocation_start + len(relocations) - segment_offset
    program[file_size_index] = updated_size
    program[memory_size_index] = updated_size
    struct.pack_into(program_layout, data, phoff + program_index * phsize, *program)

    update_relocation_tags(data, dynamic, spec, new_address, len(relocations))

    relocated_tail = (relocation_start + len(relocations) + 15) & ~15
    shift = relocated_tail - tail_start
    for i, section in enumerate(sections):
        if section[1] != 8 and section[4] >= tail_start:
            if section[2] & 2:
                raise ValueError("Cannot move an allocated trailing section")
            section[4] += shift
        if i == section_index:
            section[3:6] = (new_address, relocation_start, len(relocations))

    name_table = sections[shstr]
    original_names_offset = name_table[4] - shift
    original_names_end = original_names_offset + name_table[5]
    if not tail_start <= original_names_offset <= original_names_end <= shoff:
        raise ValueError("Unexpected section name table placement")
    if shoff + shsize * shcount != len(data):
        raise ValueError("Expected the section headers at the end of the file")

    table_name = b".data.thunder_media\0"
    name_index = name_table[5]
    name_table[5] += len(table_name)
    sections.append([name_index, 1, 3, new_table_address, mapped_start, len(media), 0, 0, word_size, 0])
    trailer = data[tail_start:original_names_end] + table_name
    new_shoff = (relocated_tail + len(trailer) + 15) & ~15
    struct.pack_into(word_format, data, 40 if fmt == 2 else 32, new_shoff)
    struct.pack_into("<H", data, 60 if fmt == 2 else 48, len(sections))

    padding = b"\0" * (mapped_start - tail_start)
    alignment = b"\0" * (relocated_tail - relocation_start - len(relocations))
    header_padding = b"\0" * (new_shoff - relocated_tail - len(trailer))
    headers = b"".join(struct.pack(section_layout, *section) for section in sections)
    return data[:tail_start] + padding + media + relocations + alignment + trailer + header_padding + headers


def enable_media(source):
    if len(source) < 5 or hashlib.sha256(source).hexdigest() != SDK_HASHES.get(source[4]):
        raise ValueError("Unsupported Thunder SDK binary")
    data = bytearray(source)
    fmt = data[4]
    spec = FORMATS[fmt]
    compare_at, old_compare, mask, shift = spec["compare"]
    if data[compare_at:compare_at + len(old_compare)] != old_compare:
        raise ValueError("Unexpected video extension table bounds check")
    limit = (ORIGINAL_EXTENSION_COUNT + len(EXTRA_EXTENSIONS)) * struct.calcsize(spec["word"])
    if limit > mask:
        raise ValueError("Video extension table exceeds its comparison range")
    compare = int.from_bytes(old_compare, "little") & ~(mask << shift)
    data[compare_at:compare_at + len(old_compare)] = (compare | (limit << shift)).to_bytes(len(old_compare), "little")
    return add_video_extensions(data, fmt)


def main():
    parser = argparse.ArgumentParser(description="Extend the media type table of the pinned Thunder SDKs.")
    parser.add_argument("original", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    updated = enable_media(args.original.read_bytes())
    with args.output.open("xb") as output:
        output.write(updated)
    print(hashlib.sha256(updated).hexdigest())


if __name__ == "__main__":
    main()

package com.fongmi.android.tv.player.subtitle;

import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AssSubtitleTranslation {

    private static final Pattern TOKENS = Pattern.compile("\\{[^}]*\\}|\\\\(?:[Nnh]|([{}]))");
    private static final Pattern DRAWING = Pattern.compile("\\\\p([0-9]+)(?![a-zA-Z])");

    static void write(byte[] bytes, Writer output, String language, SubtitleTranslationProvider provider, TranslationCancellation cancellation, TranslatedSubtitleWriter.Progress progress) throws IOException {
        write(decodeEmbedded(bytes), output, language, provider, cancellation, progress);
    }

    static void write(String script, Writer output, String language, SubtitleTranslationProvider provider, TranslationCancellation cancellation, TranslatedSubtitleWriter.Progress progress) throws IOException {
        List<Line> lines = parseLines(script, cancellation);
        Set<String> unique = collectDialogueTexts(lines, cancellation);
        Map<String, String> translations = TranslatedSubtitleWriter.translate(unique, language, provider, cancellation, progress);
        for (Line line : lines) {
            cancellation.check();
            output.write(line.prefix());
            for (Part part : line.parts()) output.write(part.render(translations));
            output.write("\n");
        }
    }

    private static Set<String> collectDialogueTexts(List<Line> lines, TranslationCancellation cancellation) throws IOException {
        Set<String> unique = new LinkedHashSet<>();
        for (Line line : lines) {
            cancellation.check();
            for (Part part : line.parts()) if (part.translate()) unique.add(part.dialogue());
        }
        if (unique.isEmpty()) throw new IOException("No ASS dialogue text");
        return unique;
    }

    private static String decodeEmbedded(byte[] bytes) throws IOException {
        Charset charset = StandardCharsets.UTF_8;
        if (bytes.length >= 2 && (bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff || bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe)) charset = StandardCharsets.UTF_16;
        String text = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        return text.startsWith("\ufeff") ? text.substring(1) : text;
    }

    private static List<Line> parseLines(String script, TranslationCancellation cancellation) throws IOException {
        List<Line> lines = new ArrayList<>();
        boolean events = false;
        int columns = 0;
        for (String raw : script.split("\\r\\n|\\n|\\r")) {
            cancellation.check();
            String line = raw.trim();
            int prefix = raw.indexOf(line);
            if (line.startsWith("[")) {
                events = "[Events]".equalsIgnoreCase(line);
                columns = 0;
            }
            if (events && startsWith(line, "Format:")) columns = countEventColumns(line.substring(7));
            if (events && startsWith(line, "Dialogue:")) lines.add(parseDialogue(raw, prefix + 9, columns));
            else lines.add(new Line(raw, List.of()));
        }
        return lines;
    }

    private static int countEventColumns(String format) throws IOException {
        String[] columns = format.split(",");
        if (columns.length < 2 || !"text".equalsIgnoreCase(columns[columns.length - 1].strip())) throw new IOException("Invalid ASS event format");
        return columns.length;
    }

    private static Line parseDialogue(String line, int start, int columns) throws IOException {
        if (columns == 0) throw new IOException("Missing ASS event format");
        int textStart = start;
        for (int column = 1; column < columns; column++) {
            int comma = line.indexOf(',', textStart);
            if (comma == -1) throw new IOException("Incomplete ASS event");
            textStart = comma + 1;
        }
        return new Line(line.substring(0, textStart), parseText(line.substring(textStart)));
    }

    private static List<Part> parseText(String text) {
        List<Part> parts = new ArrayList<>();
        Matcher tokens = TOKENS.matcher(text);
        boolean drawing = false;
        int start = 0;
        while (tokens.find()) {
            if (tokens.group(1) != null) continue;
            addText(parts, text.substring(start, tokens.start()), drawing);
            String token = tokens.group();
            parts.add(new Part(token, false));
            drawing = isDrawing(token, drawing);
            start = tokens.end();
        }
        addText(parts, text.substring(start), drawing);
        return parts;
    }

    private static void addText(List<Part> parts, String text, boolean drawing) {
        if (!text.isEmpty()) parts.add(new Part(text, !drawing && !text.isBlank()));
    }

    private static boolean isDrawing(String token, boolean drawing) {
        Matcher mode = DRAWING.matcher(token);
        while (mode.find()) drawing = !mode.group(1).matches("0+");
        return drawing;
    }

    private static boolean startsWith(String value, String prefix) {
        return value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private record Line(String prefix, List<Part> parts) {
    }

    private record Part(String value, boolean translate) {

        String dialogue() {
            return value.strip().replace("\\{", "{").replace("\\}", "}");
        }

        String render(Map<String, String> translations) {
            if (!translate) return value;
            String text = value.strip();
            int index = value.indexOf(text);
            String translated = translations.get(dialogue()).replace('{', '｛').replace('}', '｝').replace('\\', '＼').replaceAll("\\R+", " ");
            return value.substring(0, index) + translated + value.substring(index + text.length());
        }
    }
}

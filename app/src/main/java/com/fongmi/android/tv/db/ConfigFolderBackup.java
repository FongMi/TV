package com.fongmi.android.tv.db;

import android.net.Uri;
import android.util.Log;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.utils.FileChooser;
import com.github.catvod.utils.Archive;
import com.github.catvod.utils.Path;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class ConfigFolderBackup {

    public static final long MAX_ZIP_BYTES = 128L * 1024 * 1024;

    private static final long MAX_FOLDER_BYTES = 120L * 1024 * 1024;
    private static final int MAX_ENTRIES = 8192;
    private static final int MAX_DEPTH = 40;
    private static final int MAX_MANIFEST_BYTES = 1024 * 1024;
    private static final int MAX_BACKUP_BYTES = 25 * 1024 * 1024;
    private static final String SNAPSHOT = "backup.tv";
    private static final String MANIFEST = "paths.json";
    private static final String FOLDERS = "files/";
    private static final Pattern FOLDER_ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private final Backup backup;
    private final Map<File, String> folders;
    private final Map<String, String> paths;

    public static ConfigFolderBackup plan(int items) throws IOException {
        return plan(BackupSync.snapshot(items, false));
    }

    static ConfigFolderBackup plan(Backup backup) throws IOException {
        return plan(backup, Map.of(), false);
    }

    static ConfigFolderBackup plan(Backup backup, Map<String, String> localPaths, boolean requireFiles) throws IOException {
        return plan(backup, localPaths, Device.get().getUuid(), sharedRoots(), FileChooser.getCacheDir().getCanonicalFile(), storage().getCanonicalFile(), requireFiles);
    }

    boolean hasFolders() {
        return !folders.isEmpty();
    }

    private static List<File> sharedRoots() throws IOException {
        List<File> roots = new ArrayList<>();
        roots.add(Path.root().getCanonicalFile());
        for (File external : App.get().getExternalFilesDirs(null)) {
            File parent = external;
            while (parent != null && !"Android".equals(parent.getName())) parent = parent.getParentFile();
            if (parent != null) roots.add(parent.getParentFile().getCanonicalFile());
        }
        return roots;
    }

    static ConfigFolderBackup plan(Backup backup, Map<String, String> localPaths, String device, List<File> shared, File chooser, File imports, boolean requireFiles) throws IOException {
        Map<String, File> files = new LinkedHashMap<>();
        Map<File, String> folders = new LinkedHashMap<>();
        File backups = Path.backup().getCanonicalFile();
        for (Config config : backup.getConfig()) {
            String url = config.getUrl();
            if (config.isEmpty() || !url.startsWith("file://") || files.containsKey(url)) continue;
            String local = localPaths.getOrDefault(url, url);
            File file = localFile(local);
            File canonical = file.getCanonicalFile();
            if (within(canonical, backups)) continue;
            if (requireFiles && !file.exists() && !hasRoot(canonical, shared, chooser, imports)) throw new MissingConfig(local);
            if (!allowed(canonical, shared, chooser, imports)) continue;
            if (!file.isFile() || !file.canRead() || Files.isSymbolicLink(file.toPath())) {
                if (requireFiles) throw new MissingConfig(local);
                continue;
            }
            files.put(url, canonical);
            if (localPaths.containsKey(url)) addInstalledFolder(folders, canonical, imports);
        }
        addFolders(folders, files.values().stream().map(File::getParentFile).distinct().toList(), device);
        return new ConfigFolderBackup(backup, folders, archivePaths(files, folders));
    }

    private static Map<String, String> archivePaths(Map<String, File> files, Map<File, String> folders) {
        Map<String, String> paths = new LinkedHashMap<>();
        for (Map.Entry<String, File> entry : files.entrySet()) {
            File file = entry.getValue();
            Map.Entry<File, String> folder = folders.entrySet().stream().filter(root -> within(file, root.getKey())).findFirst().orElseThrow();
            String relative = folder.getKey().toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
            paths.put(entry.getKey(), folder.getValue() + "/" + relative);
        }
        return paths;
    }

    private ConfigFolderBackup(Backup backup, Map<File, String> folders, Map<String, String> paths) {
        this.backup = backup;
        this.folders = folders;
        this.paths = paths;
    }

    private static File localFile(String url) {
        File file = Path.local(url);
        if (file.isFile()) return file;
        String decoded = Uri.decode(url);
        file = Path.local(decoded);
        File path = new File(decoded.substring("file://".length()));
        return file.exists() || path.isAbsolute() ? file : Path.root(path.getPath());
    }

    private static boolean hasRoot(File file, List<File> shared, File chooser, File imports) {
        return within(file, chooser) || within(file, imports) || shared.stream().anyMatch(root -> within(file, root));
    }

    private static boolean allowed(File file, List<File> shared, File chooser, File imports) {
        File parent = file.getParentFile();
        if (parent == null) return false;
        if (!parent.equals(chooser) && within(parent, chooser)) return true;
        if (!parent.equals(imports) && within(parent, imports)) return true;
        for (File root : shared) if (!parent.equals(root) && within(parent, root) && !within(parent, new File(root, "Android"))) return true;
        return false;
    }

    private static void addInstalledFolder(Map<File, String> folders, File file, File imports) {
        File dir = file.getParentFile();
        if (dir.equals(imports) || !within(dir, imports)) return;
        while (!imports.equals(dir.getParentFile())) dir = dir.getParentFile();
        if (FOLDER_ID.matcher(dir.getName()).matches()) folders.put(dir, dir.getName());
    }

    private static void addFolders(Map<File, String> folders, List<File> directories, String device) {
        for (File dir : directories.stream().sorted(Comparator.comparingInt(file -> file.toPath().getNameCount())).toList()) {
            if (folders.keySet().stream().anyMatch(root -> within(dir, root))) continue;
            String identity = device + "\n" + dir.getPath();
            folders.put(dir, UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString());
        }
    }

    public File write() throws IOException {
        File archive = tempArchive();
        try {
            write(archive);
            return archive;
        } catch (IOException | RuntimeException e) {
            Path.clear(archive);
            throw e;
        }
    }

    void write(File archive) throws IOException {
        byte[] manifest = App.gson().toJson(paths).getBytes(StandardCharsets.UTF_8);
        if (manifest.length > MAX_MANIFEST_BYTES) throw new IOException("Too many local configuration paths");
        write(archive, manifest);
        if (archive.length() > MAX_ZIP_BYTES) throw new IOException("Configuration archive too large");
        verifyFiles(archive);
    }

    private void verifyFiles(File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            for (var entry : paths.entrySet()) if (!hasConfigFile(zip, entry.getValue())) throw new MissingConfig(entry.getKey());
        }
    }

    private void write(File archive, byte[] manifest) throws IOException {
        File backups = Path.backup().getCanonicalFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
            writeEntry(zip, SNAPSHOT, backup.encode());
            writeEntry(zip, MANIFEST, manifest);
            Budget budget = new Budget();
            for (Map.Entry<File, String> folder : folders.entrySet()) {
                File dir = folder.getKey();
                addEntry(zip, dir, dir, backups, FOLDERS + folder.getValue() + "/", budget, 0);
            }
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    private static void addEntry(ZipOutputStream zip, File root, File file, File backups, String name, Budget budget, int depth) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) return;
        File canonical = file.getCanonicalFile();
        if (within(canonical, backups)) return;
        if (!within(canonical, root) || ++budget.entries > MAX_ENTRIES - 2 || depth > MAX_DEPTH || name.contains("\\")) throw new IOException("Invalid configuration folder");
        if (file.isDirectory()) addFolder(zip, root, file, backups, name, budget, depth);
        else if (file.isFile()) addFile(zip, file, name, budget);
    }

    private static void addFolder(ZipOutputStream zip, File root, File folder, File backups, String name, Budget budget, int depth) throws IOException {
        writeEntry(zip, name, new byte[0]);
        File[] children = folder.listFiles();
        if (children == null) throw new IOException("Unable to read configuration folder");
        Arrays.sort(children);
        for (File child : children) addEntry(zip, root, child, backups, name + child.getName() + (child.isDirectory() ? "/" : ""), budget, depth + 1);
    }

    private static void addFile(ZipOutputStream zip, File file, String name, Budget budget) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        try (InputStream input = new FileInputStream(file)) {
            budget.bytes += copy(input, zip, MAX_FOLDER_BYTES - budget.bytes);
        }
        zip.closeEntry();
    }

    public static File receive(InputStream input) throws IOException {
        File archive = tempArchive();
        try (OutputStream output = Files.newOutputStream(archive.toPath())) {
            copy(input, output, MAX_ZIP_BYTES);
            return archive;
        } catch (IOException | RuntimeException e) {
            Path.clear(archive);
            throw e;
        }
    }

    private static File tempArchive() throws IOException {
        return File.createTempFile("config-sync-", ".zip", Path.cache());
    }

    static File storage() {
        return Path.files("synced-configs");
    }

    public static int restore(File archive, int items) throws IOException {
        if (!BackupSync.includes(items, BackupSync.CONFIG)) throw new IOException("Invalid configuration archive");
        return restore(archive, inspect(archive, items), (backup, paths) -> BackupSync.overwrite(backup, items));
    }

    static void restore(File archive) throws IOException {
        Contents contents = inspect(archive, snapshot -> Backup.read(new ByteArrayInputStream(snapshot)));
        restore(archive, contents, (backup, paths) -> {
            backup.restore();
            return null;
        });
    }

    static Contents inspect(File archive, int items) throws IOException {
        return inspect(archive, snapshot -> BackupSync.read(snapshot, items));
    }

    private static Contents inspect(File archive, SnapshotReader reader) throws IOException {
        if (archive.length() > MAX_ZIP_BYTES) throw new IOException("Invalid configuration archive");
        try (ZipFile zip = new ZipFile(archive)) {
            if (zip.size() > MAX_ENTRIES) throw new IOException("Too many configuration files");
            Backup backup = reader.read(readEntry(zip, SNAPSHOT, MAX_BACKUP_BYTES));
            Map<String, String> paths = readPaths(zip, backup);
            validateEntries(zip, paths);
            return new Contents(backup, paths);
        }
    }

    static synchronized <T> T restore(File archive, Contents contents, BiFunction<Backup, Map<String, String>, T> restore) throws IOException {
        File root = storage();
        if (Files.isSymbolicLink(root.toPath())) throw new IOException("Invalid configuration storage");
        Files.createDirectories(root.toPath());
        File staging = Files.createTempDirectory(root.toPath(), ".incoming-").toFile();
        File previous = new File(staging, "previous");
        boolean committed = false;
        try {
            Archive.extractZip(archive, staging, MAX_ENTRIES, MAX_FOLDER_BYTES + MAX_BACKUP_BYTES + MAX_MANIFEST_BYTES);
            Map<String, String> paths = restorePaths(contents.backup(), contents.paths(), new File(staging, FOLDERS), root);
            T result = install(staging, previous, root, () -> restore.apply(contents.backup(), paths));
            committed = true;
            return result;
        } finally {
            if (committed || Path.list(previous).isEmpty()) clean(staging);
        }
    }

    record Contents(Backup backup, Map<String, String> paths) {
    }

    private static Map<String, String> restorePaths(Backup backup, Map<String, String> paths, File files, File root) throws IOException {
        if (paths.isEmpty()) return Map.of();
        Map<String, Object> settings = new LinkedHashMap<>(backup.getPrefers());
        Map<String, String> restored = new LinkedHashMap<>();
        for (Config config : backup.getConfig()) {
            String path = paths.get(config.getUrl());
            if (path == null) continue;
            if (!new File(files, path).isFile()) throw new IOException("Missing configuration file");
            String url = "file://" + new File(root, path).getAbsolutePath();
            String key = "config_" + config.getType();
            if (config.getUrl().equals(settings.get(key))) settings.put(key, url);
            restored.put(config.getUrl(), url);
            config.setUrl(url);
        }
        backup.setPrefers(settings);
        backup.setDeletions(backup.getDeletions().stream().map(deletion -> deletion.source(restored.getOrDefault(deletion.getSource(), deletion.getSource()))).toList());
        return restored;
    }

    private static byte[] readEntry(ZipFile zip, String name, int maxBytes) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory() || entry.getSize() < 0 || entry.getSize() > maxBytes) throw new IOException("Invalid configuration archive entry");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = zip.getInputStream(entry)) {
            copy(input, bytes, maxBytes);
        }
        return bytes.toByteArray();
    }

    private static Map<String, String> readPaths(ZipFile zip, Backup backup) throws IOException {
        Set<String> urls = new HashSet<>();
        for (Config config : backup.getConfig()) if (!config.isEmpty() && config.getUrl().startsWith("file://")) urls.add(config.getUrl());
        String json = new String(readEntry(zip, MANIFEST, MAX_MANIFEST_BYTES), StandardCharsets.UTF_8);
        Map<String, String> paths = new LinkedHashMap<>();
        for (var entry : JsonParser.parseString(json).getAsJsonObject().entrySet()) {
            String path = entry.getValue().getAsString();
            if (!urls.contains(entry.getKey()) || !safePath(path, false) || !hasConfigFile(zip, path)) throw new IOException("Invalid configuration path");
            paths.put(entry.getKey(), path);
        }
        return paths;
    }

    private static boolean hasConfigFile(ZipFile zip, String path) {
        ZipEntry entry = zip.getEntry(FOLDERS + path);
        return entry != null && !entry.isDirectory();
    }

    private static void validateEntries(ZipFile zip, Map<String, String> paths) throws IOException {
        Set<String> roots = new HashSet<>();
        for (String path : paths.values()) roots.add(path.substring(0, path.indexOf('/')));
        Set<String> seen = new HashSet<>();
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            String key = entry.isDirectory() && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!seen.add(key)) throw new IOException("Duplicate configuration archive entry");
            if (SNAPSHOT.equals(name) || MANIFEST.equals(name)) continue;
            if (!name.startsWith(FOLDERS) || !safePath(name.substring(FOLDERS.length()), entry.isDirectory())) throw new IOException("Invalid configuration archive entry");
            String path = name.substring(FOLDERS.length());
            if (!roots.contains(path.substring(0, path.indexOf('/')))) throw new IOException("Unreferenced configuration folder");
        }
    }

    private static boolean safePath(String path, boolean directory) {
        if (path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0 || path.indexOf('/') < 0) return false;
        String relative = directory && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        String[] parts = relative.split("/", -1);
        if (parts.length > MAX_DEPTH + 1 || !FOLDER_ID.matcher(parts[0]).matches()) return false;
        for (String part : parts) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return directory || parts.length > 1;
    }

    private static <T> T install(File staging, File previous, File root, Supplier<T> restore) throws IOException {
        Files.createDirectory(previous.toPath());
        List<File> moved = new ArrayList<>();
        try {
            for (File folder : Path.list(new File(staging, FOLDERS))) place(folder, previous, root, moved);
            return restore.get();
        } catch (IOException | RuntimeException e) {
            rollback(moved, previous, e);
            throw e;
        }
    }

    private static void place(File folder, File previous, File root, List<File> moved) throws IOException {
        File target = new File(root, folder.getName());
        if (!folder.isDirectory() || Files.isSymbolicLink(target.toPath())) throw new IOException("Invalid configuration folder");
        if (target.exists()) Path.move(target, new File(previous, target.getName()));
        moved.add(target);
        Path.move(folder, target);
    }

    private static void rollback(List<File> moved, File previous, Exception cause) {
        for (File target : moved) {
            try {
                if (target.exists()) Path.move(target, new File(previous.getParentFile(), target.getName()));
                File saved = new File(previous, target.getName());
                if (saved.exists()) Path.move(saved, target);
            } catch (IOException e) {
                cause.addSuppressed(e);
            }
        }
    }

    private static void clean(File directory) {
        if (!Files.isSymbolicLink(directory.toPath()) && directory.isDirectory()) for (File file : Path.list(directory)) clean(file);
        if (!directory.delete()) Log.w(ConfigFolderBackup.class.getSimpleName(), "Unable to delete sync staging file");
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[16384];
        long total = 0;
        int size;
        while ((size = input.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Canceled");
            if (size > limit - total) throw new IOException("Configuration archive too large");
            output.write(buffer, 0, size);
            total += size;
        }
        return total;
    }

    private static boolean within(File file, File directory) {
        return file.toPath().startsWith(directory.toPath());
    }

    static final class MissingConfig extends IOException {

        MissingConfig(String path) {
            super(path);
        }
    }

    private static final class Budget {

        int entries;
        long bytes;
    }

    private interface SnapshotReader {

        Backup read(byte[] snapshot) throws IOException;
    }
}

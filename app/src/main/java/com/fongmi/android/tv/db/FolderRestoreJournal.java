package com.fongmi.android.tv.db;

import com.github.catvod.utils.Path;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

final class FolderRestoreJournal {

    private static final String PENDING = ".restore-";
    private static final String COMPLETED = ".restored-";
    private static final String PLAN = "install.txt";
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    static File create(File root) throws IOException {
        return Files.createDirectory(new File(root, PENDING + UUID.randomUUID()).toPath()).toFile();
    }

    static void install(File stage, List<String> paths) throws IOException {
        List<Transfer> transfers = transfers(stage, paths);
        for (Transfer transfer : transfers) transfer.prepare();
        Path.writeAtomically(new File(stage, PLAN), String.join("\n", paths).getBytes(StandardCharsets.UTF_8));
        for (Transfer transfer : transfers) transfer.install();
    }

    static void recover(AppDatabase db, String active) throws IOException {
        File root = ConfigFolderBackup.storage();
        BackupAssets.checkLink(root);
        String committed = committed(db);
        for (File stage : Path.list(root)) {
            if (stage.getName().equals(active)) continue;
            if (isStage(stage, PENDING)) finish(db, stage, committed);
            else if (isStage(stage, COMPLETED)) cleanup(stage, PENDING + stage.getName().substring(COMPLETED.length()));
        }
        if (committed != null && !committed.equals(active) && Files.notExists(new File(root, committed).toPath())) db.getPendingSettingsDao().clearInstallation();
    }

    static void finish(AppDatabase db, File stage) throws IOException {
        finish(db, stage, committed(db));
    }

    private static void finish(AppDatabase db, File stage, String committed) throws IOException {
        String name = stage.getName();
        boolean keep = name.equals(committed);
        File plan = new File(stage, PLAN);
        if (!keep && plan.isFile()) rollback(stage, Files.readAllLines(plan.toPath(), StandardCharsets.UTF_8));
        File retired = new File(stage.getParentFile(), COMPLETED + name.substring(PENDING.length()));
        Path.move(stage, retired);
        cleanup(retired, name);
        if (keep) db.getPendingSettingsDao().clearInstallation();
    }

    private static void rollback(File stage, List<String> paths) throws IOException {
        List<Transfer> transfers = transfers(stage, paths);
        for (int i = transfers.size() - 1; i >= 0; i--) transfers.get(i).rollback();
    }

    private static List<Transfer> transfers(File stage, List<String> paths) throws IOException {
        List<Transfer> transfers = new ArrayList<>();
        for (String path : paths) {
            if (path.startsWith(BackupAssets.PREFIX)) {
                File outside = externalStage(stage.getName());
                BackupAssets.checkLink(outside);
                transfers.add(new Transfer(new File(stage, path), new File(outside, "incoming/" + path), new File(outside, "previous/" + path), BackupAssets.destination(path)));
            } else {
                if (!path.startsWith(ConfigFolderBackup.FOLDERS) || !ID.matcher(path.substring(ConfigFolderBackup.FOLDERS.length())).matches()) throw new IOException("Invalid configuration folder in restore journal");
                File target = new File(stage.getParentFile(), path.substring(ConfigFolderBackup.FOLDERS.length()));
                BackupAssets.checkLink(target);
                File incoming = new File(stage, path);
                transfers.add(new Transfer(incoming, incoming, new File(stage, "previous/" + path), target));
            }
        }
        return transfers;
    }

    private static File externalStage(String name) throws IOException {
        File storage = BackupAssets.storage();
        BackupAssets.checkLink(storage);
        return new File(storage, name);
    }

    private static boolean isStage(File file, String prefix) {
        String name = file.getName();
        return name.startsWith(prefix) && ID.matcher(name.substring(prefix.length())).matches() && file.isDirectory() && !Files.isSymbolicLink(file.toPath());
    }

    private static String committed(AppDatabase db) {
        byte[] value = db.getPendingSettingsDao().installation();
        return value == null ? null : new String(value, StandardCharsets.UTF_8);
    }

    private static void cleanup(File stage, String name) throws IOException {
        if (new File(stage, BackupAssets.PREFIX).isDirectory()) {
            if (!BackupAssets.isStorageAvailable()) throw new IOException("Backup storage unavailable");
            remove(externalStage(name));
        }
        remove(stage);
    }

    private static void remove(File path) throws IOException {
        if (!Files.isSymbolicLink(path.toPath()) && path.isDirectory()) for (File file : Path.list(path)) remove(file);
        Files.deleteIfExists(path.toPath());
    }

    private record Transfer(File extracted, File incoming, File previous, File target) {

        void prepare() throws IOException {
            if (!incoming.equals(extracted)) Path.writeAtomically(incoming, extracted);
            if (Files.isSymbolicLink(incoming.toPath()) || target.exists() && incoming.isDirectory() != target.isDirectory()) throw new IOException("Invalid restore destination");
        }

        void install() throws IOException {
            if (target.exists()) move(target, previous);
            move(incoming, target);
        }

        void rollback() throws IOException {
            if (!incoming.getParentFile().isDirectory()) throw new IOException("Restore staging directory unavailable");
            if (!incoming.exists() && target.exists()) move(target, incoming);
            if (previous.exists()) move(previous, target);
            if (!incoming.exists()) throw new IOException("Unable to roll back " + target);
        }

        private static void move(File from, File to) throws IOException {
            Files.createDirectories(to.getParentFile().toPath());
            Path.move(from, to);
        }
    }
}

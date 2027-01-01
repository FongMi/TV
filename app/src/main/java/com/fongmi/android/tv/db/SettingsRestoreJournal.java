package com.fongmi.android.tv.db;

import android.util.Log;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.Notify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SettingsRestoreJournal {

    private static final int CHUNK_SIZE = 64 * 1024;

    public static void recoverAtStartup() {
        try {
            synchronized (BackupSync.class) {
                recover(AppDatabase.get());
            }
        } catch (RuntimeException e) {
            Log.e(SettingsRestoreJournal.class.getSimpleName(), "Unable to finish restoring settings", e);
            Notify.show(R.string.restore_fail);
        }
    }

    public static void recover(AppDatabase db) {
        recover(db, null);
    }

    public static void recover(AppDatabase db, String installation) {
        try {
            FolderRestoreJournal.recover(db, installation);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<PendingSettings> pending = db.getPendingSettingsDao().findAll();
        if (pending.isEmpty()) return;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (PendingSettings chunk : pending) bytes.write(chunk.data(), 0, chunk.data().length);
        Backup backup = Backup.parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        WebDavSetting.clearDownloadEtags(WebDavSetting.RECORDS);
        commit(db, backup.prepareSettingsRestore());
    }

    public static void stage(AppDatabase db, Backup backup, String installation) {
        List<PendingSettings> chunks = new ArrayList<>();
        if (installation != null) chunks.add(new PendingSettings(-1, installation.getBytes(StandardCharsets.UTF_8)));
        if (backup != null && !backup.getPrefers().isEmpty()) addSettings(chunks, backup.settingsBytes());
        if (!chunks.isEmpty()) db.getPendingSettingsDao().insert(chunks);
    }

    private static void addSettings(List<PendingSettings> chunks, byte[] bytes) {
        for (int offset = 0; offset < bytes.length; offset += CHUNK_SIZE) chunks.add(new PendingSettings(offset, Arrays.copyOfRange(bytes, offset, Math.min(offset + CHUNK_SIZE, bytes.length))));
    }

    public static boolean finish(AppDatabase db, Backup.SettingsRestore settings, Runnable saveState) {
        try {
            saveState.run();
            return settings != null && commit(db, settings);
        } catch (RuntimeException e) {
            throw new CommittedRestoreException(e);
        }
    }

    private static boolean commit(AppDatabase db, Backup.SettingsRestore settings) {
        boolean changed = settings != null && settings.commit();
        db.getPendingSettingsDao().clear();
        return changed;
    }

    static final class CommittedRestoreException extends IllegalStateException {

        CommittedRestoreException(RuntimeException cause) {
            super("Unable to finish restoring settings", cause);
        }
    }
}

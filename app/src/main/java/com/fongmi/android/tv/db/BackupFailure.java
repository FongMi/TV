package com.fongmi.android.tv.db;

import androidx.annotation.StringRes;

import com.fongmi.android.tv.R;
import com.google.gson.JsonParseException;

import java.io.EOFException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.zip.ZipException;

public final class BackupFailure extends IOException {

    public enum Reason {
        NO_CONFIG("no-config", R.string.backup_error_no_config),
        FILE_TYPE("file-type", R.string.backup_error_file_type),
        READ("read", R.string.backup_error_read),
        INVALID("invalid", R.string.backup_error_invalid),
        TOO_LARGE("too-large", R.string.backup_error_too_large),
        PREPARE("prepare", R.string.backup_error_prepare),
        WRITE("write", R.string.backup_error_write),
        INSTALL("install", R.string.backup_error_install),
        APPLY("apply", R.string.backup_error_apply),
        SETTINGS("settings", R.string.backup_error_settings);

        private final String code;
        private final @StringRes int message;

        Reason(String code, @StringRes int message) {
            this.code = code;
            this.message = message;
        }

        public String code() {
            return code;
        }

        @StringRes
        public int message() {
            return message;
        }

        public static Reason fromCode(String code) {
            for (Reason reason : values()) if (reason.code.equals(code)) return reason;
            return null;
        }
    }

    private final Reason reason;

    public BackupFailure(Reason reason) {
        this(reason, null);
    }

    public BackupFailure(Reason reason, Throwable cause) {
        super(reason.code(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public static BackupFailure invalid(Throwable cause) {
        return cause instanceof BackupFailure failure ? failure : new BackupFailure(Reason.INVALID, cause);
    }

    public static Reason forRestore(Throwable cause) {
        if (cause instanceof BackupFailure failure) return failure.reason();
        if (cause instanceof SettingsRestoreJournal.CommittedRestoreException) return Reason.SETTINGS;
        if (cause instanceof ConfigFolderBackup.InstallFailure) return Reason.INSTALL;
        if (cause instanceof FileNotFoundException || cause instanceof SecurityException) return Reason.READ;
        if (cause instanceof ZipException || cause instanceof EOFException || cause instanceof JsonParseException || cause instanceof IllegalArgumentException) return Reason.INVALID;
        return cause instanceof IOException ? Reason.READ : Reason.APPLY;
    }
}

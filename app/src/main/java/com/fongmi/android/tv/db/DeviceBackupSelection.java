package com.fongmi.android.tv.db;

public record DeviceBackupSelection(int items, Mode mode, boolean folders, String historySource) {

    private static final String SCOPED = "_source";

    public static DeviceBackupSelection parse(int items, String mode, String folders, String source) {
        boolean scoped = !source.isEmpty();
        if (mode == null || scoped != mode.endsWith(SCOPED) || !"true".equals(folders) && !"false".equals(folders)) throw new IllegalArgumentException("Invalid sync mode");
        if (scoped) mode = mode.substring(0, mode.length() - SCOPED.length());
        DeviceBackupSelection selection = new DeviceBackupSelection(items, Mode.parse(mode), Boolean.parseBoolean(folders), source);
        if (!selection.valid()) throw new IllegalArgumentException("Invalid selection");
        return selection;
    }

    public boolean valid() {
        return BackupSync.valid(items) && (!folders || BackupSync.includes(items, BackupSync.CONFIG)) && (!mode.merges() || BackupSync.recordsOnly(items)) && validHistorySource();
    }

    private boolean validHistorySource() {
        return historySource.isEmpty() || BackupSync.recordsOnly(items) && BackupSync.includes(items, BackupSync.HISTORY) && historySource.matches("[0-9a-f]{64}");
    }

    public String wireMode() {
        return historySource.isEmpty() ? mode.value : mode.value + SCOPED;
    }

    public enum Mode {
        UPLOAD("upload"), DOWNLOAD("download"), MERGE_UPLOAD("merge_upload"), MERGE_DOWNLOAD("merge_download"), BOTH("merge_both");

        private final String value;

        Mode(String value) {
            this.value = value;
        }

        private static Mode parse(String value) {
            for (Mode mode : values()) if (mode.value.equals(value)) return mode;
            throw new IllegalArgumentException("Invalid sync mode");
        }

        public boolean sends() {
            return this != DOWNLOAD && this != MERGE_DOWNLOAD;
        }

        public boolean receives() {
            return this != UPLOAD && this != MERGE_UPLOAD;
        }

        public boolean merges() {
            return this != UPLOAD && this != DOWNLOAD;
        }
    }
}

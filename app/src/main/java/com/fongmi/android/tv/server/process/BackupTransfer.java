package com.fongmi.android.tv.server.process;

import static fi.iki.elonen.NanoHTTPD.newFixedLengthResponse;

import android.app.Activity;
import android.os.SystemClock;
import android.view.WindowManager;

import androidx.appcompat.app.AlertDialog;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.ConfigFolderBackup;
import com.fongmi.android.tv.db.DeviceBackupSelection;
import com.fongmi.android.tv.db.DeviceBackupSelection.Mode;
import com.fongmi.android.tv.server.Nano;
import com.fongmi.android.tv.ui.dialog.BackupConfirmationDialog;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.Path;

import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Method;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.Status;
import fi.iki.elonen.NanoHTTPD.ResponseException;

public final class BackupTransfer {

    public static final String APPROVAL_PATH = "/sync/backup/confirm";
    public static final String PATH = "/sync/backup";
    public static final String ARCHIVE_PATH = "/sync/backup/files";
    public static final String APPROVAL_HEADER = "x-backup-approval";
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long APPROVAL_DURATION_MS = TimeUnit.MINUTES.toMillis(2);
    private static final int MAX_APPROVAL_BYTES = 4096;

    private final Semaphore request = new Semaphore(1);
    private Approval approval;

    public static boolean isRequest(String url) {
        return APPROVAL_PATH.equals(url) || requestLimit(url) > 0;
    }

    public static long requestLimit(String url) {
        if (PATH.equals(url)) return MAX_BYTES;
        if (ARCHIVE_PATH.equals(url)) return ConfigFolderBackup.MAX_ZIP_BYTES + 16384;
        return 0;
    }

    public static String path(DeviceBackupSelection selection) {
        return selection.folders() ? ARCHIVE_PATH : PATH;
    }

    public Response serve(IHTTPSession session, String url) {
        boolean confirm = APPROVAL_PATH.equals(url);
        if (session.getMethod() == Method.GET) return confirm ? noStore(Nano.ok(Device.get().getUuid())) : error(Status.NOT_FOUND, "Approval endpoint required");
        if (session.getMethod() != Method.POST) return error(Status.METHOD_NOT_ALLOWED, "POST required");
        if (!request.tryAcquire()) return error(Status.CONFLICT, "Sync already in progress");
        try {
            return confirm ? requestApproval(session) : transfer(session, url);
        } finally {
            request.release();
        }
    }

    private Response requestApproval(IHTTPSession session) {
        if (!sizeAllowed(session, 1, MAX_APPROVAL_BYTES)) return error(Status.BAD_REQUEST, "Invalid confirmation request size");
        DeviceBackupSelection selection;
        try {
            Nano.parseBody(session, new HashMap<>());
            Map<String, String> params = session.getParms();
            Device device = Device.get();
            if (!device.canRename() || !device.getUuid().equals(params.get("target"))) return error(Status.FORBIDDEN, "Wrong device");
            selection = DeviceBackupSelection.parse(Integer.parseInt(params.get("items")), params.get("mode"), params.get("folders"), params.getOrDefault("history_source", ""));
        } catch (IOException | ResponseException | IllegalArgumentException e) {
            return error(Status.BAD_REQUEST, "Invalid confirmation request");
        }
        if (approval != null && !approval.expired()) return error(Status.CONFLICT, "Sync already approved");
        String address = session.getRemoteIpAddress();
        if (!confirm(selection, sender(address, session.getParms().get("sender")))) return error(Status.FORBIDDEN, "Sync declined or expired");
        approval = new Approval(selection, address, UUID.randomUUID().toString(), SystemClock.elapsedRealtime() + APPROVAL_DURATION_MS);
        return noStore(Nano.ok(approval.token()));
    }

    private Response transfer(IHTTPSession session, String url) {
        if (approval == null || !approval.matches(session, url)) return error(Status.FORBIDDEN, "Sync approval required");
        DeviceBackupSelection selection = approval.selection();
        approval = null;
        if (!sizeAllowed(session, selection.mode().sends() ? 1 : 0, selection.mode().sends() ? requestLimit(url) : 0)) return error(Status.BAD_REQUEST, "Invalid backup size");
        try {
            if (!selection.mode().sends()) return selection.folders() ? export(ConfigFolderBackup.plan(selection.items())) : export(selection);
            return receive(session, selection);
        } catch (IOException | ResponseException | RuntimeException e) {
            return error(Status.BAD_REQUEST, "Invalid backup data");
        }
    }

    private Response receive(IHTTPSession session, DeviceBackupSelection selection) throws IOException, ResponseException {
        Map<String, String> files = new HashMap<>();
        Nano.parseBody(session, files);
        if (selection.folders()) {
            String archive = files.get("archive");
            if (archive == null) throw new IOException("Missing configuration archive");
            return applied(ConfigFolderBackup.restore(new File(archive), selection.items()));
        }
        Backup backup = BackupSync.read(session.getParms().get("snapshot"), selection.items(), selection.historySource());
        if (selection.mode() == Mode.BOTH) {
            String snapshot = BackupSync.exchange(backup, selection.items(), selection.historySource(), MAX_BYTES);
            return completed(snapshot);
        }
        if (selection.mode().merges()) return applied(BackupSync.merge(backup, selection.items(), selection.historySource()));
        return applied(BackupSync.overwrite(backup, selection.items(), selection.historySource()));
    }

    private boolean sizeAllowed(IHTTPSession session, long min, long max) {
        try {
            long size = Long.parseLong(session.getHeaders().get("content-length"));
            return size >= min && size <= max;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private Response error(Status status, String message) {
        Response response = noStore(Nano.error(status, message));
        response.closeConnection(true);
        return response;
    }

    private Response noStore(Response response) {
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    private Response applied(int missing) {
        return completed(Integer.toString(missing));
    }

    private Response completed(String result) {
        App.post(() -> Notify.show(R.string.device_backup_done));
        return noStore(Nano.ok(result));
    }

    private Response export(DeviceBackupSelection selection) throws IOException {
        String snapshot = BackupSync.create(selection.items(), selection.historySource());
        if (snapshot.length() > MAX_BYTES) return error(Status.BAD_REQUEST, "Backup too large");
        return noStore(Nano.ok(snapshot));
    }

    private Response export(ConfigFolderBackup plan) throws IOException {
        File archive = plan.write();
        try {
            FilterInputStream data = new FilterInputStream(new FileInputStream(archive)) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        Path.clear(archive);
                    }
                }
            };
            return noStore(newFixedLengthResponse(Status.OK, "application/zip", data, archive.length()));
        } catch (IOException e) {
            Path.clear(archive);
            throw e;
        }
    }

    private boolean confirm(DeviceBackupSelection selection, String sender) {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        App.post(() -> showConfirmation(answer, selection, sender));
        try {
            return answer.get(35, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (TimeoutException | ExecutionException e) {
            return false;
        } finally {
            answer.complete(false);
        }
    }

    private String sender(String address, String name) {
        if (name == null) return address;
        String displayName = name.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim();
        if (displayName.isEmpty()) return address;
        return displayName.substring(0, Math.min(displayName.length(), 60));
    }

    private void showConfirmation(CompletableFuture<Boolean> answer, DeviceBackupSelection selection, String sender) {
        if (answer.isDone()) return;
        Activity activity = App.activity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            answer.complete(false);
            return;
        }
        int message = switch (selection.mode()) {
            case UPLOAD -> R.string.device_backup_receive_request;
            case MERGE_UPLOAD -> R.string.device_backup_receive_merge;
            case BOTH -> R.string.device_backup_receive_both;
            default -> R.string.device_backup_send_request;
        };
        AlertDialog dialog = BackupConfirmationDialog.create(activity, R.string.device_backup_title, activity.getString(message, sender), R.string.device_backup_allow,
                () -> answer.complete(activity == App.activity() && !activity.isFinishing() && !activity.isDestroyed()));
        dialog.setOnDismissListener(view -> answer.complete(false));
        try {
            dialog.show();
            answer.whenCompleteAsync((allowed, error) -> dialog.dismiss(), App::post);
        } catch (WindowManager.BadTokenException e) {
            answer.complete(false);
        }
    }

    private record Approval(DeviceBackupSelection selection, String address, String token, long deadline) {

        private boolean matches(IHTTPSession session, String url) {
            return !expired() && path(selection).equals(url) && address.equals(session.getRemoteIpAddress()) && token.equals(session.getHeaders().get(APPROVAL_HEADER));
        }

        private boolean expired() {
            return SystemClock.elapsedRealtime() >= deadline;
        }
    }
}

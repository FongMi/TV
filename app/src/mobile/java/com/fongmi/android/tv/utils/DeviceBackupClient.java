package com.fongmi.android.tv.utils;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.db.BackupFailure;
import com.fongmi.android.tv.db.BackupFailure.Reason;
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.ConfigFolderBackup;
import com.fongmi.android.tv.db.DeviceBackupSelection;
import com.fongmi.android.tv.server.process.BackupTransfer;
import com.github.catvod.utils.Path;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.Proxy;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class DeviceBackupClient {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(Constant.TIMEOUT_SYNC, TimeUnit.MILLISECONDS)
            .callTimeout(50, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build();
    private static final OkHttpClient FOLDER_CLIENT = CLIENT.newBuilder()
            .callTimeout(4, TimeUnit.MINUTES)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build();

    private final Device device;
    private Call call;
    private boolean canceled;

    public DeviceBackupClient(Device device) {
        this.device = device;
    }

    public String sync(DeviceBackupSelection selection, BackupProgress progress) {
        try {
            return syncDevice(selection, progress);
        } catch (BackupFailure e) {
            return ResUtil.getString(e.reason().message());
        } catch (InterruptedIOException e) {
            return ResUtil.getString(R.string.backup_error_timeout);
        } catch (IOException | RuntimeException e) {
            return ResUtil.getString(R.string.backup_error_connection);
        }
    }

    private String syncDevice(DeviceBackupSelection selection, BackupProgress progress) throws IOException {
        String url = RemoteDeviceUrl.page(device.getIp(), BackupTransfer.APPROVAL_PATH);
        String error = checkDevice(url);
        if (error != null) return error;
        if (selection.mode().sends()) progress.step(R.string.backup_progress_collect);
        File archive = createArchive(selection, progress);
        try {
            RequestBody body = prepareBody(selection, archive);
            progress.step(R.string.device_backup_wait, device.getDisplayName());
            return transfer(url, selection, body, progress);
        } finally {
            Path.clear(archive);
        }
    }

    private File createArchive(DeviceBackupSelection selection, BackupProgress progress) throws BackupFailure {
        if (!selection.folders() || !selection.mode().sends()) return null;
        try {
            return ConfigFolderBackup.plan(selection.items(), progress).write();
        } catch (BackupFailure e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BackupFailure(Reason.PREPARE, e);
        }
    }

    private String transfer(String url, DeviceBackupSelection selection, RequestBody body, BackupProgress progress) throws IOException {
        String token;
        try (Response response = approval(url, selection)) {
            if (response.code() == 400 && (selection.mode().merges() || !selection.historySource().isEmpty())) return ResUtil.getString(R.string.device_backup_unsupported);
            String error = syncError(response);
            if (error != null) return error;
            token = readResponse(response);
            if (token.isEmpty()) return ResUtil.getString(R.string.device_backup_missing_approval);
        }
        progress.step(R.string.device_backup_progress);
        return send(selection, body, token, progress);
    }

    private String checkDevice(String url) throws IOException {
        try (Response response = newCall(CLIENT, new Request.Builder().url(url).build()).execute()) {
            String error = syncError(response);
            if (error != null) return error;
            return device.getUuid().equals(readResponse(response)) ? null : ResUtil.getString(R.string.device_identity_invalid);
        }
    }

    private Response approval(String url, DeviceBackupSelection selection) throws IOException {
        FormBody body = new FormBody.Builder().add("target", device.getUuid()).add("sender", Device.get().getName())
                .add("items", Integer.toString(selection.items())).add("mode", selection.wireMode())
                .add("folders", Boolean.toString(selection.folders())).add("history_source", selection.historySource()).build();
        return newCall(CLIENT, new Request.Builder().url(url).post(body).build()).execute();
    }

    private RequestBody body(DeviceBackupSelection selection, File archive) throws IOException {
        if (!selection.mode().sends()) return new FormBody.Builder().build();
        if (archive == null) return new FormBody.Builder().add("snapshot", BackupSync.create(selection.items(), selection.historySource())).build();
        return new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("archive", "configurations.zip", RequestBody.create(archive, MediaType.get("application/zip"))).build();
    }

    private RequestBody prepareBody(DeviceBackupSelection selection, File archive) throws BackupFailure {
        try {
            RequestBody body = body(selection, archive);
            if (body.contentLength() > BackupTransfer.requestLimit(BackupTransfer.path(selection))) throw new BackupFailure(Reason.TOO_LARGE);
            return body;
        } catch (BackupFailure e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BackupFailure(Reason.PREPARE, e);
        }
    }

    private String send(DeviceBackupSelection selection, RequestBody body, String token, BackupProgress progress) throws IOException {
        String url = RemoteDeviceUrl.page(device.getIp(), BackupTransfer.path(selection));
        Request request = new Request.Builder().url(url).header(BackupTransfer.APPROVAL_HEADER, token).post(body).build();
        Call transfer = newCall(selection.folders() ? FOLDER_CLIENT : CLIENT, request);
        try (Response response = transfer.execute()) {
            String error = syncError(response);
            if (error == null) applyResponse(selection, transfer, response, progress);
            return error;
        } catch (BackupFailure e) {
            throw e;
        } catch (IOException e) {
            if (!selection.mode().sends()) throw e;
            return ResUtil.getString(R.string.device_backup_unconfirmed);
        }
    }

    private void applyResponse(DeviceBackupSelection selection, Call transfer, Response response, BackupProgress progress) throws IOException {
        if (selection.mode().receives() && selection.folders()) {
            receiveArchive(selection.items(), transfer, response.body(), progress);
            return;
        }
        String result = readResponse(response);
        if (transfer.isCanceled()) throw new IOException("Sync closed");
        if (!selection.mode().receives()) {
            int missing;
            try {
                missing = Integer.parseInt(result);
            } catch (NumberFormatException e) {
                throw new BackupFailure(Reason.INVALID, e);
            }
            if (missing > 0) progress.skip(R.string.device_backup_missing, missing);
            return;
        }
        Backup backup;
        try {
            backup = BackupSync.read(result, selection.items(), selection.historySource());
        } catch (IOException | RuntimeException e) {
            throw BackupFailure.invalid(e);
        }
        progress.step(R.string.backup_progress_apply);
        try {
            if (selection.mode().merges()) BackupSync.merge(backup, selection.items(), selection.historySource(), progress);
            else BackupSync.overwrite(backup, selection.items(), selection.historySource(), progress);
        } catch (RuntimeException e) {
            throw new BackupFailure(BackupFailure.forRestore(e), e);
        }
    }

    private void receiveArchive(int items, Call transfer, ResponseBody body, BackupProgress progress) throws IOException {
        if (body.contentLength() > ConfigFolderBackup.MAX_ZIP_BYTES) throw new BackupFailure(Reason.TOO_LARGE);
        progress.step(R.string.backup_progress_read);
        File archive = ConfigFolderBackup.receive(body.byteStream());
        try {
            if (transfer.isCanceled()) throw new IOException("Sync closed");
            try {
                ConfigFolderBackup.restore(archive, items, progress);
            } catch (IOException | RuntimeException e) {
                throw new BackupFailure(BackupFailure.forRestore(e), e);
            }
        } finally {
            Path.clear(archive);
        }
    }

    private String syncError(Response response) {
        if (response.isSuccessful() && response.body() != null) return null;
        Reason reason = Reason.fromCode(response.header(BackupTransfer.FAILURE_HEADER));
        if (reason != null) return ResUtil.getString(R.string.device_backup_remote_error, ResUtil.getString(reason.message()));
        int message = switch (response.code()) {
            case 403 -> R.string.device_backup_declined;
            case 404 -> R.string.device_backup_unsupported;
            case 409 -> R.string.device_backup_busy;
            default -> R.string.device_backup_http_error;
        };
        return ResUtil.getString(message, response.code());
    }

    private String readResponse(Response response) throws IOException {
        ResponseBody body = response.body();
        if (body.contentLength() > BackupTransfer.MAX_BYTES || body.source().request(BackupTransfer.MAX_BYTES + 1L)) throw new BackupFailure(Reason.TOO_LARGE);
        return body.string();
    }

    private synchronized Call newCall(OkHttpClient client, Request request) throws IOException {
        if (canceled) throw new IOException("Sync closed");
        return call = client.newCall(request);
    }

    public synchronized void cancel() {
        canceled = true;
        if (call != null) call.cancel();
    }

}

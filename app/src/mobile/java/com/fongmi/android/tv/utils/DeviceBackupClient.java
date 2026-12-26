package com.fongmi.android.tv.utils;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Backup;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.ConfigFolderBackup;
import com.fongmi.android.tv.db.DeviceBackupSelection;
import com.fongmi.android.tv.server.process.BackupTransfer;
import com.github.catvod.utils.Path;

import java.io.File;
import java.io.IOException;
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

    public Result sync(DeviceBackupSelection selection, ConfigFolderBackup plan, Runnable onRequest, Runnable onApproved) throws IOException {
        String url = RemoteDeviceUrl.page(device.getIp(), BackupTransfer.APPROVAL_PATH);
        int error = checkDevice(url);
        if (error != 0) return new Result(error, 0);
        File archive = plan == null ? null : plan.write();
        try {
            RequestBody body = body(selection, archive);
            if (body.contentLength() > BackupTransfer.requestLimit(BackupTransfer.path(selection))) throw new IOException("Backup too large");
            onRequest.run();
            return transfer(url, selection, body, onApproved);
        } finally {
            Path.clear(archive);
        }
    }

    private Result transfer(String url, DeviceBackupSelection selection, RequestBody body, Runnable onApproved) throws IOException {
        String token;
        try (Response response = approval(url, selection)) {
            if (response.code() == 400 && (selection.mode().merges() || !selection.historySource().isEmpty())) return new Result(R.string.device_backup_unsupported, 0);
            int error = syncError(response);
            if (error != 0) return new Result(error, 0);
            token = readResponse(response);
            if (token.isEmpty()) throw new IOException("Missing sync approval");
        }
        onApproved.run();
        return send(selection, body, token);
    }

    private int checkDevice(String url) throws IOException {
        try (Response response = newCall(CLIENT, new Request.Builder().url(url).build()).execute()) {
            if (response.code() == 404) return R.string.device_backup_unsupported;
            if (!response.isSuccessful() || response.body() == null || !device.getUuid().equals(readResponse(response))) return R.string.device_identity_invalid;
            return 0;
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

    private Result send(DeviceBackupSelection selection, RequestBody body, String token) throws IOException {
        String url = RemoteDeviceUrl.page(device.getIp(), BackupTransfer.path(selection));
        Request request = new Request.Builder().url(url).header(BackupTransfer.APPROVAL_HEADER, token).post(body).build();
        Call transfer = newCall(selection.folders() ? FOLDER_CLIENT : CLIENT, request);
        try (Response response = transfer.execute()) {
            int error = syncError(response);
            return error == 0 ? new Result(0, applyResponse(selection, transfer, response)) : new Result(error, 0);
        }
    }

    private int applyResponse(DeviceBackupSelection selection, Call transfer, Response response) throws IOException {
        if (selection.mode().receives() && selection.folders()) return receiveArchive(selection.items(), transfer, response.body());
        String result = readResponse(response);
        if (transfer.isCanceled()) throw new IOException("Sync closed");
        if (!selection.mode().receives()) return Integer.parseInt(result);
        Backup backup = BackupSync.read(result, selection.items(), selection.historySource());
        return selection.mode().merges() ? BackupSync.merge(backup, selection.items(), selection.historySource()) : BackupSync.overwrite(backup, selection.items(), selection.historySource());
    }

    private int receiveArchive(int items, Call transfer, ResponseBody body) throws IOException {
        if (body.contentLength() > ConfigFolderBackup.MAX_ZIP_BYTES) throw new IOException("Configuration archive too large");
        File archive = ConfigFolderBackup.receive(body.byteStream());
        try {
            if (transfer.isCanceled()) throw new IOException("Sync closed");
            return ConfigFolderBackup.restore(archive, items);
        } finally {
            Path.clear(archive);
        }
    }

    private int syncError(Response response) {
        if (response.isSuccessful() && response.body() != null) return 0;
        return switch (response.code()) {
            case 403 -> R.string.device_backup_declined;
            case 404 -> R.string.device_backup_unsupported;
            case 409 -> R.string.device_backup_busy;
            default -> R.string.device_backup_failed;
        };
    }

    private String readResponse(Response response) throws IOException {
        ResponseBody body = response.body();
        if (body.contentLength() > BackupTransfer.MAX_BYTES || body.source().request(BackupTransfer.MAX_BYTES + 1L)) throw new IOException("Backup too large");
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

    public record Result(int error, int missing) {}
}

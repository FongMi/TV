package com.fongmi.android.tv.utils;

import android.app.Activity;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.Nullable;
import androidx.media3.common.MimeTypes;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.activity.FileActivity;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Task;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public final class FileChooser {

    private static final Map<String, String> FONT_TYPES = Map.of("ttf", "font/ttf", "otf", "font/otf", "ttc", "font/collection", "otc", "font/collection");

    private final ActivityResultLauncher<Intent> launcher;

    public static FileChooser from(ActivityResultLauncher<Intent> launcher) {
        return new FileChooser(launcher);
    }

    private FileChooser(ActivityResultLauncher<Intent> launcher) {
        this.launcher = launcher;
    }

    public static File getCacheDir() {
        return Path.cache("chooser");
    }

    public void show() {
        show("*/*", new String[]{"*/*"});
    }

    public void show(String[] mimeTypes) {
        show("*/*", mimeTypes);
    }

    public void show(String mimeType, String[] mimeTypes) {
        show(mimeType, mimeTypes, false);
    }

    public void show(String[] mimeTypes, boolean multiple) {
        show("*/*", mimeTypes, multiple);
    }

    public void showExtension(String extension) {
        launch(createIntent("*/*", new String[0], false), new String[]{extension});
    }

    private void show(String mimeType, String[] mimeTypes, boolean multiple) {
        launch(createIntent(mimeType, getSystemTypes(mimeTypes), multiple), mimeTypes);
    }

    private void launch(Intent intent, String[] accepted) {
        if (useInternal(intent)) intent.setClass(App.get(), FileActivity.class).putExtra(Intent.EXTRA_MIME_TYPES, accepted);
        launcher.launch(intent);
    }

    private static String[] getSystemTypes(String[] types) {
        return Arrays.stream(types).filter(type -> !TextUtils.isEmpty(type)).map(FileChooser::getSystemType).filter(type -> !type.isEmpty()).distinct().toArray(String[]::new);
    }

    private static String getSystemType(String type) {
        String value = type.trim().toLowerCase(Locale.ROOT);
        if (!value.startsWith(".")) return value;
        String mimeType = getMimeType(value);
        return mimeType == null ? "*/*" : mimeType;
    }

    private static Intent createIntent(String mimeType, String[] mimeTypes, boolean multiple) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType(mimeType)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
                .putExtra("android.content.extra.SHOW_ADVANCED", true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (mimeTypes.length > 0) intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        return intent;
    }

    private static boolean useInternal(Intent intent) {
        if (Util.isLeanback()) return true;
        List<ResolveInfo> resolveInfos = App.get().getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
        return resolveInfos.stream().noneMatch(FileChooser::isUsable);
    }

    private static boolean isUsable(ResolveInfo resolveInfo) {
        String packageName = resolveInfo.activityInfo == null ? null : resolveInfo.activityInfo.packageName;
        return packageName != null && !packageName.contains("frameworkpackagestubs");
    }

    public static List<File> listFiles(File directory, Intent request) {
        String[] accepted = request.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        if (accepted == null || accepted.length == 0) accepted = new String[]{request.getType()};
        List<String> types = Arrays.stream(accepted).filter(type -> !TextUtils.isEmpty(type)).map(type -> normalizeFontType(type.trim().toLowerCase(Locale.ROOT))).filter(type -> !type.isEmpty()).toList();
        List<File> files = Path.list(directory);
        if (types.isEmpty() || types.contains("*/*")) return files;
        return files.stream().filter(file -> file.isDirectory() || matchesType(file, types)).toList();
    }

    private static boolean matchesType(File file, List<String> types) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (types.stream().anyMatch(type -> type.startsWith(".") && name.endsWith(type))) return true;
        String mimeType = getMimeType(SubtitleFile.getExtension(name));
        String actual = mimeType == null ? "application/octet-stream" : mimeType;
        return types.stream().anyMatch(type -> ClipDescription.compareMimeTypes(actual, type));
    }

    private static String normalizeFontType(String type) {
        return switch (type) {
            case "application/x-font-ttf" -> "font/ttf";
            case "application/x-font-opentype" -> "font/otf";
            default -> type;
        };
    }

    @Nullable
    private static String getMimeType(String extension) {
        if (extension.isEmpty()) return null;
        String suffix = extension.substring(1);
        String fontType = FONT_TYPES.get(suffix);
        if (fontType != null) return fontType;
        String subtitleType = SubtitleFile.isSubtitleExtension(extension) ? SubtitleFile.getMimeType("file" + extension) : null;
        return subtitleType != null ? subtitleType : MimeTypeMap.getSingleton().getMimeTypeFromExtension(suffix);
    }

    @Nullable
    public static Uri getSelectedUri(ActivityResult result) {
        return result.getResultCode() == Activity.RESULT_OK ? getSelectedUri(result.getData()) : null;
    }

    @Nullable
    private static Uri getSelectedUri(@Nullable Intent data) {
        Uri uri = data == null ? null : data.getData();
        return isFileSource(uri) ? uri : null;
    }

    public static void getUri(ActivityResult result, Consumer<Uri> callback) {
        if (result.getResultCode() == Activity.RESULT_OK) getUri(result.getData(), callback);
    }

    public static void getUri(@Nullable Intent data, Consumer<Uri> callback) {
        Uri uri = getSelectedUri(data);
        if (uri != null && persistReadPermission(data, uri)) callback.accept(uri);
    }

    public static boolean persistReadPermission(@Nullable Intent data, Uri uri) {
        int grants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
        if (data == null || !ContentResolver.SCHEME_CONTENT.equalsIgnoreCase(uri.getScheme()) || (data.getFlags() & grants) != grants) return true;
        try {
            App.get().getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException | IllegalArgumentException e) {
            Notify.show(Notify.getError(R.string.error_file_open, e));
            return false;
        }
        return true;
    }

    public static void getFileUri(ActivityResult result, Consumer<Uri> callback) {
        if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) getFileUri(result.getData().getData(), callback);
    }

    public static void getFileUri(@Nullable Uri uri, Consumer<Uri> callback) {
        getFileUri(uri, callback, () -> {});
    }

    public static void getFileUri(@Nullable Uri uri, Consumer<Uri> callback, Runnable onFailure) {
        if (!isFileSource(uri)) return;
        Task.execute(() -> resolveFileUri(uri, callback, onFailure));
    }

    private static void resolveFileUri(Uri uri, Consumer<Uri> callback, Runnable onFailure) {
        try {
            Uri file = resolveFileUri(uri);
            App.post(() -> callback.accept(file));
        } catch (IOException | SecurityException | IllegalArgumentException e) {
            App.post(() -> {
                Notify.show(Notify.getError(R.string.error_file_open, e));
                onFailure.run();
            });
        }
    }

    private static Uri resolveFileUri(Uri uri) throws IOException {
        File file = getLocalFile(uri);
        return file == null ? materialize(uri, getCacheFile(uri)) : Uri.fromFile(file);
    }

    @Nullable
    public static File getLocalFile(Uri uri) {
        try {
            String path = getLocalPath(App.get(), uri);
            if (TextUtils.isEmpty(path)) return null;
            File file = new File(path);
            return file.isFile() && file.canRead() ? file : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static String getLocalPath(Context context, Uri uri) {
        if (DocumentsContract.isDocumentUri(context, uri)) return getDocumentPath(context, uri);
        if (ContentResolver.SCHEME_CONTENT.equalsIgnoreCase(uri.getScheme())) return getDataColumn(context, uri);
        if (ContentResolver.SCHEME_FILE.equalsIgnoreCase(uri.getScheme())) return uri.getPath();
        return null;
    }

    @Nullable
    private static String getDocumentPath(Context context, Uri uri) {
        String docId = DocumentsContract.getDocumentId(uri);
        String[] split = docId.split(":", 2);
        if (isExternalStorageDocument(uri)) return getExternalStoragePath(docId, split);
        if (isDownloadsDocument(uri)) return getDownloadPath(context, docId);
        if (isMediaDocument(uri)) return getMediaPath(context, split);
        return null;
    }

    @Nullable
    private static String getExternalStoragePath(String docId, String[] split) {
        if (split.length < 2) return null;
        if ("primary".equalsIgnoreCase(split[0])) return new File(Environment.getExternalStorageDirectory(), split[1]).getPath();
        return "/storage/" + docId.replace(":", "/");
    }

    @Nullable
    private static String getDownloadPath(Context context, String docId) {
        try {
            if (docId.startsWith("raw:")) return docId.substring(4);
            boolean mediaStoreId = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && docId.startsWith("msf:");
            long id = Long.parseLong(mediaStoreId ? docId.substring(4) : docId);
            Uri download = mediaStoreId ? ContentUris.withAppendedId(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL), id) : ContentUris.withAppendedId(Uri.parse("content://downloads/public_downloads"), id);
            return getDataColumn(context, download);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static String getMediaPath(Context context, String[] split) {
        if (split.length < 2) return null;
        Uri contentUri = getMediaUri(split[0]);
        return getDataColumn(context, ContentUris.withAppendedId(contentUri, Long.parseLong(split[1])));
    }

    private static Uri getMediaUri(String type) {
        String volume = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? MediaStore.VOLUME_EXTERNAL : "external";
        return switch (type) {
            case "image" -> MediaStore.Images.Media.getContentUri(volume);
            case "video" -> MediaStore.Video.Media.getContentUri(volume);
            case "audio" -> MediaStore.Audio.Media.getContentUri(volume);
            default -> MediaStore.Files.getContentUri(volume);
        };
    }

    @Nullable
    private static String getDataColumn(Context context, Uri uri) {
        String[] projection = {MediaStore.MediaColumns.DATA};
        try (Cursor cursor = context.getContentResolver().query(uri, projection, null, null, null)) {
            return cursor == null || !cursor.moveToFirst() ? null : cursor.getString(cursor.getColumnIndexOrThrow(projection[0]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static File getCacheFile(Uri uri) {
        String name = getFileName(uri);
        File dir = new File(getCacheDir(), Crypto.md5(uri.toString()));
        return new File(dir, name == null ? "file" : name);
    }

    @Nullable
    private static String getFileName(Uri uri) {
        String name = FileUtil.getDisplayName(uri, "");
        int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(separator + 1).replace('\0', '_');
        return TextUtils.isEmpty(name) || ".".equals(name) || "..".equals(name) ? null : name;
    }

    private static Uri materialize(Uri uri, File target) throws IOException {
        Path.writeAtomically(target, uri);
        return Uri.fromFile(target);
    }

    private static boolean isExternalStorageDocument(Uri uri) {
        return "com.android.externalstorage.documents".equals(uri.getAuthority());
    }

    private static boolean isDownloadsDocument(Uri uri) {
        return "com.android.providers.downloads.documents".equals(uri.getAuthority());
    }

    private static boolean isMediaDocument(Uri uri) {
        return "com.android.providers.media.documents".equals(uri.getAuthority());
    }

    public static boolean isFileSource(@Nullable Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        return ContentResolver.SCHEME_CONTENT.equalsIgnoreCase(scheme) || ContentResolver.SCHEME_FILE.equalsIgnoreCase(scheme);
    }

    public static boolean isLiveSource(@Nullable Intent intent) {
        if (intent == null || !isFileSource(intent.getData())) return false;
        String path = FileUtil.getDisplayName(intent.getData()).toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u")) return true;
        if (!"text/plain".equalsIgnoreCase(intent.getType())) return false;
        String extension = path.substring(path.lastIndexOf('.') + 1);
        return switch (extension) {
            case "strm", "m3u8", "mpd", "torrent", "mp4", "mkv", "flv", "mp3", "m4a", "aac", "ts", "webm", "mov", "avi", "wav", "ogg", "wmv", "iso", "m2ts" -> false;
            default -> true;
        };
    }
}

package com.fongmi.android.tv.utils;

import static com.github.catvod.utils.Util.substring;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.text.Html;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.github.catvod.utils.Shell;

import java.net.NetworkInterface;
import java.text.Normalizer;
import java.util.Formatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Util {

    public static final String EPISODE_MEDIA_TAGS = "2160p|1080p|720p|480p|4k|h\\.?26[45]|x26[45]|mp4";
    public static final String EPISODE_ORDINAL = "(?:\\d{1,4}|[一二三四五六七八九十]{1,3})";

    private static final String FILE_SIZE = "\\d+(?:[.,]\\d+)?\\s*(?:[kmgt]i?b|b)";
    private static final Pattern SIZE_TAG = Pattern.compile("(?:\\[\\s*" + FILE_SIZE + "\\s*\\]|【\\s*" + FILE_SIZE + "\\s*】|\\(\\s*" + FILE_SIZE + "\\s*\\)|（\\s*" + FILE_SIZE + "\\s*）|(?<!\\S)" + FILE_SIZE + "(?!\\S))\\s*", Pattern.CASE_INSENSITIVE);
    private static final String CHINESE_DIGITS = "零一二三四五六七八九";
    private static final String RESOLUTION = "(?:2160|1080|720|480)(?:p|(?=[中日英韩韓国國粤粵繁简簡]))";
    private static final Pattern EPISODE = Pattern.compile("(?i)第\\s*(" + EPISODE_ORDINAL + ")\\s*[集話话期]|(?<![a-z])e(?:p(?:isode)?)?[. _-]*(?!" + RESOLUTION + ")(\\d{1,4})(?!\\d)");
    private static final Pattern EPISODE_METADATA = Pattern.compile("(?i)\\[(?!\\d{1,3}(?:v\\d{1,2})?\\])[^\\]]*\\]|\\([^)]*\\)|【[^】]*】"
            + "|(?<!\\d)\\d{1,2}年\\s*[a-z]\\s*[班組组]"
            + "|(?<![a-z])v\\d{1,2}(?=[\\]. ]|$)|(?<![a-z])s(?:eason)?\\s*\\d{1,4}|\\d{1,4}(?:\\s*[-~–—至到/]\\s*\\d{1,4})?\\s*[季部]"
            + "|更新?至?\\s*\\d{1,4}|字幕[._-]\\d{1,4}(?=\\.|$)|(?<!\\S)\\d\\s+(?=(?:[国國粤粵][语語])?\\d{2,3}(?:[._ ]|$))"
            + "|(?<!\\d)(?:19|20)\\d{2}(?!\\d)|(?<!\\d)" + FILE_SIZE + "(?![a-z])|(?<!\\d)" + RESOLUTION + "|" + EPISODE_MEDIA_TAGS
            + "|(?:aac|ddp?|e?ac3|flac|dts)(?:[. -]?[257]\\.[01])?|hdr10|\\d{1,3}[ -]?(?:fps|帧|幀|bit|audios?)");
    private static final Pattern EPISODE_NUMBER = Pattern.compile("(?<!\\d)\\d{1,4}(?!\\d)");
    private static final Pattern EPISODE_TOKEN = Pattern.compile("(?i)(?<!\\S)\\d{1,4}(?=[繁简簡]?(?:\\s|[\\s._-]*(?:\\.[a-z]{2,5})?$))");

    public static void toggleFullscreen(Activity activity, boolean fullscreen) {
        if (fullscreen) hideSystemUI(activity);
        else showSystemUI(activity);
    }

    public static void moveToBackground(Activity activity) {
        try {
            activity.moveTaskToBack(true);
        } catch (NullPointerException ignored) {
            activity.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    public static void hideSystemUI(Activity activity) {
        hideSystemUI(activity.getWindow());
    }

    public static void hideSystemUI(Window window) {
        WindowInsetsControllerCompat insets = WindowCompat.getInsetsController(window, window.getDecorView());
        insets.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        insets.hide(WindowInsetsCompat.Type.systemBars());
    }

    public static void showSystemUI(Activity activity) {
        showSystemUI(activity.getWindow());
    }

    public static void showSystemUI(Window window) {
        WindowCompat.getInsetsController(window, window.getDecorView()).show(WindowInsetsCompat.Type.systemBars());
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }

    public static void showKeyboard(View view) {
        if (!view.requestFocus()) return;
        InputMethodManager imm = (InputMethodManager) App.get().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) view.postDelayed(() -> imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT), 250);
    }

    public static void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) App.get().getSystemService(Context.INPUT_METHOD_SERVICE);
        IBinder windowToken = view.getWindowToken();
        if (imm == null || windowToken == null) return;
        imm.hideSoftInputFromWindow(windowToken, 0);
    }

    public static float getBrightness(Activity activity) {
        try {
            float value = activity.getWindow().getAttributes().screenBrightness;
            if (WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL >= value && value >= WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF) return value;
            return Settings.System.getFloat(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS) / 255;
        } catch (Exception e) {
            return 0.5f;
        }
    }

    public static CharSequence getClipText() {
        ClipboardManager manager = (ClipboardManager) App.get().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clipData = manager == null ? null : manager.getPrimaryClip();
        if (clipData == null || clipData.getItemCount() == 0) return "";
        return clipData.getItemAt(0).getText();
    }

    public static void copy(String text) {
        try {
            ClipboardManager manager = (ClipboardManager) App.get().getSystemService(Context.CLIPBOARD_SERVICE);
            manager.setPrimaryClip(ClipData.newPlainText("", text));
            Notify.show(R.string.copied);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static String removeSize(String text) {
        return SIZE_TAG.matcher(text).replaceAll(" ");
    }

    public static int getNumber(String text) {
        if (text == null || text.isEmpty()) return -1;
        String label = Normalizer.normalize(text, Normalizer.Form.NFKC);
        Matcher episode = EPISODE.matcher(label);
        int number = -1;
        while (episode.find()) {
            String ordinal = episode.group(1);
            int current = ordinal == null ? Integer.parseInt(episode.group(2)) : parseOrdinal(ordinal, -1);
            if (current < 0 || number >= 0 && number != current) return -1;
            number = current;
        }
        if (number >= 0) return number;
        String name = EPISODE_METADATA.matcher(label).replaceAll(" ");
        Matcher digits = EPISODE_NUMBER.matcher(name);
        if (!digits.find()) return -1;
        number = Integer.parseInt(digits.group());
        if (!digits.find()) return number;
        Matcher token = EPISODE_TOKEN.matcher(name);
        if (!token.find() || digits.find(token.end())) return -1;
        return Integer.parseInt(token.group());
    }

    public static int parseOrdinal(String value, int fallback) {
        if (Character.isDigit(value.charAt(0))) return Integer.parseInt(value);
        if (value.length() == 1 && value.charAt(0) != '十') return CHINESE_DIGITS.indexOf(value.charAt(0));
        int ten = value.indexOf('十');
        if (ten < 0 || ten > 1 || value.length() - ten > 2 || ten != value.lastIndexOf('十')) return fallback;
        int tens = ten == 0 ? 1 : CHINESE_DIGITS.indexOf(value.charAt(0));
        int units = ten == value.length() - 1 ? 0 : CHINESE_DIGITS.indexOf(value.charAt(ten + 1));
        return 10 * tens + units;
    }

    public static String clean(String text) {
        if (!text.contains("<")) return text.trim();
        text = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().replace('\u00A0', ' ').replace('\u3000', ' ');
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\r?\\n")) sb.append(line.trim()).append('\n');
        return sb.toString().trim();
    }

    public static String getAndroidId() {
        try {
            String id = Settings.Secure.getString(App.get().getContentResolver(), Settings.Secure.ANDROID_ID);
            if (TextUtils.isEmpty(id)) throw new NullPointerException();
            return id;
        } catch (Exception e) {
            return "0000000000000000";
        }
    }

    public static String getSerial() {
        return Shell.exec("getprop ro.serialno").replace("\n", "");
    }

    public static String getMac(String name) {
        try {
            StringBuilder sb = new StringBuilder();
            NetworkInterface nif = NetworkInterface.getByName(name);
            if (nif.getHardwareAddress() == null) return "";
            for (byte b : nif.getHardwareAddress()) sb.append(String.format("%02X:", b));
            return substring(sb.toString());
        } catch (Exception e) {
            return "";
        }
    }

    public static String getDeviceName() {
        String model = Build.MODEL;
        String manufacturer = Build.MANUFACTURER;
        return model.startsWith(manufacturer) ? model : manufacturer + " " + model;
    }

    public static boolean isLeanback() {
        return "leanback".equals(BuildConfig.FLAVOR);
    }

    public static boolean isMobile() {
        return "mobile".equals(BuildConfig.FLAVOR);
    }

    public static boolean isFullscreen(Activity activity) {
        if (activity == null || activity.getWindow() == null) return false;
        return isLeanback() || (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0;
    }

    public static String format(StringBuilder builder, Formatter formatter, long timeMs) {
        try {
            return androidx.media3.common.util.Util.getStringForTime(builder, formatter, timeMs);
        } catch (Exception e) {
            return "";
        }
    }

    public static String timeMs(long timeMs) {
        StringBuilder sb = new StringBuilder();
        return format(sb, new Formatter(sb, Locale.getDefault()), timeMs);
    }
}

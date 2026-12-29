package com.fongmi.android.tv;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.activity.KeepActivity;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

import java.util.List;

public final class KeepNotification {

    public static final String ACTION = BuildConfig.APPLICATION_ID.concat(".keep_updates");
    private static final String CHANNEL = "keep";
    private static final int ID = 9531;

    public static void open(Activity activity) {
        activity.startActivity(new Intent(activity, KeepActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    static void cancel() {
        NotificationManagerCompat.from(App.get().getBaseContext()).cancel(ID);
    }

    public static boolean cancelIfRead() {
        if (Keep.getUnread().count() != 0) return false;
        cancel();
        return true;
    }

    static void showResult(int count, int checked, int failed) {
        if (Util.isLeanback() && !(App.activity() instanceof KeepActivity)) return;
        if (count > 0) Notify.show(ResUtil.getString(R.string.keep_updated, count));
        else if (failed > 0) Notify.show(ResUtil.getString(R.string.keep_checked, checked, failed));
        else Notify.show(checked == 0 ? R.string.keep_no_sources : R.string.keep_no_updates);
    }

    static void show(List<Keep> items) {
        Context context = App.get().getBaseContext();
        String title = context.getString(R.string.keep_updates);
        Keep first = items.get(0);
        String text = items.size() == 1 ? describe(first) : context.getString(R.string.keep_updates_more, first.getVodName(), items.size());
        boolean posted = post(context, title, text, items);
        boolean showToast = Util.isLeanback() ? App.activity() instanceof KeepActivity : !posted && App.activity() != null;
        if (showToast) Notify.show(items.size() == 1 ? title + "\n" + text : text);
    }

    private static String describe(Keep item) {
        return item.getVodName() + " " + item.getUpdate().getLabel();
    }

    private static boolean post(Context context, String title, String text, List<Keep> items) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (!manager.areNotificationsEnabled() || !prepareChannel(manager)) return false;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text).setContentIntent(contentIntent(context)).setAutoCancel(true);
        if (Util.isLeanback()) builder.setSilent(true);
        if (items.size() > 1) builder.setStyle(inbox(items));
        manager.notify(ID, builder.build());
        return true;
    }

    private static boolean prepareChannel(NotificationManagerCompat manager) {
        manager.createNotificationChannel(new NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(ResUtil.getString(R.string.keep_notifications)).build());
        NotificationChannelCompat channel = manager.getNotificationChannelCompat(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManagerCompat.IMPORTANCE_NONE;
    }

    private static NotificationCompat.InboxStyle inbox(List<Keep> items) {
        NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle();
        for (int i = 0; i < Math.min(items.size(), 5); i++) style.addLine(describe(items.get(i)));
        return style;
    }

    private static PendingIntent contentIntent(Context context) {
        Intent intent = new Intent(context, HomeActivity.class).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        return PendingIntent.getActivity(context, ID, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}

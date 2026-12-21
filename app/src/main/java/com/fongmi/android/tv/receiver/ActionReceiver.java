package com.fongmi.android.tv.receiver;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.PlaybackService;

public class ActionReceiver extends BroadcastReceiver {

    public static PendingIntent getPendingIntent(Context context, String action, String controlId) {
        Intent intent = new Intent(context, ActionReceiver.class).setAction(action).setData(Uri.fromParts("playback", controlId, null));
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        PlaybackService service = Server.get().getService();
        Uri target = intent.getData();
        if (service != null && target != null) service.dispatchControl(target.getSchemeSpecificPart(), intent.getAction());
    }
}

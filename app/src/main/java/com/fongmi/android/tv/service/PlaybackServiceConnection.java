package com.fongmi.android.tv.service;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Notify;

public final class PlaybackServiceConnection extends AndroidViewModel implements ServiceConnection {

    private ServiceConnection listener;
    private ConnectedService connection;
    private String searchQuery;
    private boolean bound;

    public PlaybackServiceConnection(@NonNull Application application) {
        super(application);
    }

    public void attach(ServiceConnection listener) {
        this.listener = listener;
        if (connection == null) bind();
        else listener.onServiceConnected(connection.name(), connection.binder());
    }

    public void detach(ServiceConnection listener) {
        if (this.listener == listener) this.listener = null;
    }

    public void playFromSearch(String query) {
        searchQuery = query;
        if (connection == null) bind();
        else completeMediaSearch();
    }

    public void cancelMediaSearch() {
        searchQuery = null;
    }

    private void bind() {
        if (bound) return;
        Application application = getApplication();
        application.startService(new Intent(application, PlaybackService.class));
        Intent intent = new Intent(application, PlaybackService.class).setAction(PlaybackService.LOCAL_BIND_ACTION);
        bound = application.bindService(intent, this, Context.BIND_AUTO_CREATE);
        if (!bound) {
            application.unbindService(this);
            completeMediaSearch();
        }
    }

    private void completeMediaSearch() {
        if (searchQuery == null) return;
        String query = searchQuery;
        cancelMediaSearch();
        if (connection != null && connection.binder() instanceof PlaybackService.LocalBinder local) local.getService().playFromSearch(query);
        else Notify.show(R.string.error_play_url);
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        connection = new ConnectedService(name, binder);
        if (listener != null) listener.onServiceConnected(name, binder);
        completeMediaSearch();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        connection = null;
        if (listener != null) listener.onServiceDisconnected(name);
        completeMediaSearch();
    }

    @Override
    protected void onCleared() {
        listener = null;
        connection = null;
        cancelMediaSearch();
        if (bound) {
            getApplication().unbindService(this);
            bound = false;
        }
    }

    private record ConnectedService(ComponentName name, IBinder binder) {}
}

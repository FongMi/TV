package com.fongmi.android.tv.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.session.MediaSession;

class MediaClients {

    private volatile boolean browserBound;

    void bind() {
        browserBound = true;
    }

    void unbind() {
        browserBound = false;
    }

    boolean hasAny(@Nullable MediaSession session, @NonNull String packageName) {
        if (browserBound) return true;
        if (session == null) return false;
        for (MediaSession.ControllerInfo controller : session.getConnectedControllers()) {
            if (isExternal(controller, packageName)) return true;
        }
        return false;
    }

    boolean isExternal(@NonNull MediaSession.ControllerInfo controller, @NonNull String packageName) {
        return controller.getControllerVersion() != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION && !isSelf(controller, packageName);
    }

    boolean isSelf(@NonNull MediaSession.ControllerInfo controller, @NonNull String packageName) {
        return packageName.equals(controller.getPackageName());
    }
}

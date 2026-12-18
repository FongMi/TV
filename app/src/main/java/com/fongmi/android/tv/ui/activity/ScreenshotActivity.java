package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult;

import com.fongmi.android.tv.server.ScreenshotSession;
import com.fongmi.android.tv.service.ScreenshotService;
import com.github.catvod.crawler.SpiderDebug;

public class ScreenshotActivity extends ComponentActivity {

    private static final String EXTRA_CODE = "code";

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new StartActivityForResult(), this::onConsent);
    private ScreenshotSession session;

    public static void start(Activity activity, String code) {
        activity.startActivity(new Intent(activity, ScreenshotActivity.class).putExtra(EXTRA_CODE, code));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        session = ScreenshotSession.find(getIntent().getStringExtra(EXTRA_CODE));
        if (session == null || !session.isOpen()) finish();
        else if (savedInstanceState == null) requestConsent();
    }

    private void requestConsent() {
        try {
            launcher.launch(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent());
        } catch (RuntimeException e) {
            fail(e);
            finish();
        }
    }

    private void onConsent(ActivityResult result) {
        if (session == null) {
            finish();
            return;
        }
        try {
            Intent consent = result.getData();
            if (result.getResultCode() != RESULT_OK || consent == null) session.deny();
            else if (session.grant()) ScreenshotService.start(this, session.code(), consent);
        } catch (RuntimeException e) {
            fail(e);
        }
        finish();
    }

    private void fail(RuntimeException error) {
        SpiderDebug.log(error);
        session.fail(error);
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && session != null) session.deny();
        super.onDestroy();
    }
}

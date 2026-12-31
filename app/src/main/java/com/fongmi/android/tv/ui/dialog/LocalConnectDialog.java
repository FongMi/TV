package com.fongmi.android.tv.ui.dialog;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogPhoneConnectBinding;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.QRCode;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Arrays;
import java.util.List;

public class LocalConnectDialog extends BaseAlertDialog {

    private static final String TAG = "local-connect";
    private static final String INPUT = "input";

    private DialogPhoneConnectBinding binding;

    public static void show(FragmentActivity activity, String tab) {
        PermissionUtil.requestLocalNetwork(activity, granted -> {
            if (granted) showConnect(activity.getSupportFragmentManager(), tab, View.NO_ID);
        });
    }

    static boolean showInput(Fragment fragment) {
        return showConnect(fragment.getChildFragmentManager(), "settings", View.NO_ID);
    }

    static void bindInput(DialogFragment host, View button, EditText... fields) {
        for (EditText field : fields) rememberInput(button, field);
        button.setOnClickListener(view -> {
            List<EditText> inputs = Arrays.stream(fields).filter(LocalConnectDialog::canEdit).toList();
            if (view.getTag(R.id.remoteInput) instanceof EditText last && inputs.contains(last)) requestInput(host, last);
            else if (inputs.size() == 1) requestInput(host, inputs.get(0));
            else if (!inputs.isEmpty()) selectInput(host, view, inputs);
        });
    }

    private static void rememberInput(View button, EditText field) {
        View.OnFocusChangeListener listener = field.getOnFocusChangeListener();
        field.setOnFocusChangeListener((view, focused) -> {
            if (listener != null) listener.onFocusChange(view, focused);
            if (focused) button.setTag(R.id.remoteInput, field);
        });
    }

    private static boolean canEdit(EditText input) {
        return input.isShown() && input.isEnabled() && input.getKeyListener() != null;
    }

    private static void selectInput(DialogFragment host, View anchor, List<EditText> inputs) {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        for (EditText input : inputs) {
            menu.getMenu().add(input.getHint()).setOnMenuItemClickListener(item -> {
                requestInput(host, input);
                return true;
            });
        }
        menu.show();
    }

    private static void requestInput(DialogFragment host, EditText input) {
        PermissionUtil.requestLocalNetwork(host, granted -> {
            if (!granted || !host.isAdded() || !canEdit(input)) return;
            if (!input.requestFocusFromTouch()) return;
            showConnect(host.getChildFragmentManager(), "settings", input.getId());
        });
    }

    static void dismissInput(Fragment fragment) {
        if (fragment.getChildFragmentManager().findFragmentByTag(TAG) instanceof LocalConnectDialog dialog) dialog.dismiss();
    }

    private static boolean showConnect(FragmentManager manager, String tab, int input) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return false;
        if (!Server.get().start()) {
            Notify.show(R.string.server_start_failed);
            return false;
        }
        Bundle args = new Bundle();
        args.putString("tab", tab);
        args.putInt(INPUT, input);
        LocalConnectDialog dialog = new LocalConnectDialog();
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
        return true;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogPhoneConnectBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setBackground(new ColorDrawable(Color.TRANSPARENT)).setBackgroundInsetStart(0).setBackgroundInsetEnd(0).setBackgroundInsetTop(0).setBackgroundInsetBottom(0).setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        String tab = requireArguments().getString("tab");
        String url = Server.get().getPageAddress(tab);
        binding.getRoot().setImageBitmap(QRCode.getWhiteBitmap(url, QRCode.DEFAULT_SIZE, 4));
    }

    @Override
    public void onStart() {
        super.onStart();
        int size = ResUtil.dp2px(QRCode.DEFAULT_SIZE);
        requireDialog().getWindow().setLayout(size, size);
        if (requireArguments().getInt(INPUT, View.NO_ID) != View.NO_ID) EventBus.getDefault().register(this);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() != ServerEvent.Type.SETTING || !requireDialog().isShowing() || getParentFragmentManager().isStateSaved()) return;
        if (!(getParentFragment() instanceof DialogFragment host) || host.getDialog() == null) return;
        if (!(host.requireDialog().getCurrentFocus() instanceof EditText input) || input.getId() != requireArguments().getInt(INPUT)) return;
        if (!canEdit(input)) return;
        input.setText(event.text());
        input.setSelection(input.length());
        dismiss();
    }

    @Override
    public void onStop() {
        if (EventBus.getDefault().isRegistered(this)) EventBus.getDefault().unregister(this);
        super.onStop();
    }
}

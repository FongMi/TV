package com.fongmi.android.tv.ui.base;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityFileBinding;
import com.fongmi.android.tv.ui.adapter.FileAdapter;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.github.catvod.utils.Path;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

public abstract class BaseFileActivity extends BaseActivity implements FileAdapter.OnClickListener {

    private static final String DIRECTORY = "directory";
    private static final String SELECTION = "selection";

    protected ActivityFileBinding mBinding;
    private final Set<File> selected = new LinkedHashSet<>();
    private FileAdapter adapter;
    private File directory;
    private boolean multiple;

    protected abstract void onDirectoryChanged(File directory);

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityFileBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        multiple = getIntent().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        mBinding.recycler.setHasFixedSize(true);
        mBinding.recycler.setAdapter(adapter = new FileAdapter(this, selected::contains));
        mBinding.confirm.setVisibility(multiple ? View.VISIBLE : View.GONE);
        mBinding.confirm.setOnClickListener(this::onConfirm);
        restoreSelection(savedInstanceState);
        updateConfirm();
        PermissionUtil.requestFile(this, granted -> openDirectory(savedInstanceState));
    }

    private void restoreSelection(@Nullable Bundle state) {
        if (!multiple || state == null) return;
        ArrayList<String> paths = state.getStringArrayList(SELECTION);
        if (paths != null) for (String path : paths) selected.add(new File(path));
    }

    private void openDirectory(@Nullable Bundle state) {
        if (isFinishing() || isDestroyed()) return;
        String path = state == null ? null : state.getString(DIRECTORY);
        File restored = path == null ? null : new File(path);
        update(restored != null && restored.isDirectory() ? restored : Path.root());
    }

    private void update(File directory) {
        this.directory = directory;
        adapter.addAll(FileChooser.listFiles(directory, getIntent()));
        onDirectoryChanged(directory);
        mBinding.progressLayout.showContent(true, adapter.getItemCount());
    }

    @Override
    public void onItemClick(File file) {
        if (file.isDirectory()) {
            update(file);
        } else if (!isReadableFile(file)) {
            selected.remove(file);
            onFileUnavailable();
        } else if (multiple) {
            toggleSelection(file);
        } else {
            setResult(RESULT_OK, new Intent().setData(Uri.fromFile(file)));
            finish();
        }
    }

    private void toggleSelection(File file) {
        if (!selected.remove(file)) selected.add(file);
        adapter.updateSelection(file);
        updateConfirm();
    }

    private void updateConfirm() {
        boolean enabled = !selected.isEmpty();
        mBinding.confirm.setEnabled(enabled);
        mBinding.confirm.setFocusable(enabled);
    }

    private void onConfirm(View view) {
        if (selected.isEmpty()) return;
        if (selected.removeIf(file -> !isReadableFile(file))) {
            onFileUnavailable();
            return;
        }
        Iterator<File> files = selected.iterator();
        ClipData clip = ClipData.newRawUri(null, Uri.fromFile(files.next()));
        while (files.hasNext()) clip.addItem(new ClipData.Item(Uri.fromFile(files.next())));
        Intent result = new Intent().setPackage(getPackageName());
        result.setClipData(clip);
        setResult(RESULT_OK, result);
        finish();
    }

    private void onFileUnavailable() {
        if (directory != null) update(directory);
        updateConfirm();
        Notify.show(R.string.error_file_open);
    }

    private static boolean isReadableFile(File file) {
        return file.isFile() && file.canRead();
    }

    @Override
    protected void onBackInvoked() {
        File parent = directory == null ? null : directory.getParentFile();
        if (parent == null || Path.root().equals(directory)) super.onBackInvoked();
        else update(parent);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (directory != null) outState.putString(DIRECTORY, directory.getAbsolutePath());
        if (selected.isEmpty()) return;
        ArrayList<String> paths = new ArrayList<>(selected.size());
        for (File file : selected) paths.add(file.getAbsolutePath());
        outState.putStringArrayList(SELECTION, paths);
    }
}

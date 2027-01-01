package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.databinding.ActivityKeepBinding;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.adapter.KeepAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.ui.dialog.KeepSettingDialog;
import com.fongmi.android.tv.utils.Notify;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public class KeepActivity extends BaseActivity implements KeepAdapter.OnClickListener, KeepSettingDialog.Listener {

    private ActivityKeepBinding mBinding;
    private KeepAdapter mAdapter;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, KeepActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityKeepBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setRecyclerView();
        getKeep(false);
        if (savedInstanceState == null) OneShotPreDrawListener.add(mBinding.recycler, this::focusFirst);
        KeepUpdater.schedule();
    }

    @Override
    protected void initEvent() {
        mBinding.setting.setOnClickListener(this::onSetting);
    }

    private void onSetting(View view) {
        KeepSettingDialog.show(getSupportFragmentManager());
    }

    @Override
    protected void onResume() {
        super.onResume();
        WebDavSync.onRecordsOpened(BackupSync.KEEP);
    }

    private void setRecyclerView() {
        mBinding.recycler.setHasFixedSize(true);
        ((SimpleItemAnimator) mBinding.recycler.getItemAnimator()).setSupportsChangeAnimations(false);
        mBinding.recycler.setAdapter(mAdapter = new KeepAdapter(this));
        mBinding.recycler.setLayoutManager(new GridLayoutManager(this, Product.getColumn()));
        mBinding.recycler.addItemDecoration(new SpaceItemDecoration(mBinding.recycler, R.dimen.vod_list_spacing));
    }

    private void getKeep(boolean scroll) {
        mAdapter.setItems(Keep.getFavorites(), () -> {
            int count = mAdapter.getItemCount();
            if (mAdapter.isDelete() && count == 0) mAdapter.setDelete(false);
            mBinding.progressLayout.showContent(true, count);
            if (scroll) mBinding.recycler.scrollToPosition(0);
            else if (mAdapter.isDelete()) restoreDeleteFocus(count);
        });
    }

    private void restoreDeleteFocus(int count) {
        RecyclerView recycler = mBinding.recycler;
        View focused = recycler.getFocusedChild();
        if (focused == null || recycler.getChildAdapterPosition(focused) != RecyclerView.NO_POSITION) return;
        int position = Math.min(recycler.getChildLayoutPosition(focused), count - 1);
        if (recycler.findViewHolderForAdapterPosition(position) == null) recycler.scrollToPosition(position);
        OneShotPreDrawListener.add(recycler, () -> focusAfterDelete(position));
    }

    private void focusAfterDelete(int position) {
        RecyclerView recycler = mBinding.recycler;
        View focused = recycler.getFocusedChild();
        if (!mAdapter.isDelete() || (focused != null && recycler.getChildAdapterPosition(focused) != RecyclerView.NO_POSITION)) return;
        var holder = recycler.findViewHolderForAdapterPosition(position);
        if (holder != null) holder.itemView.requestFocus();
        else focusFirst();
    }

    private void focusFirst() {
        View first = mBinding.recycler.getLayoutManager().getChildAt(0);
        if (first != null) first.requestFocus();
    }

    @Override
    public void onSort(boolean recent) {
        if (Setting.isKeepRecent() == recent) return;
        Setting.putKeepRecent(recent);
        getKeep(true);
        KeepUpdater.schedule();
    }

    private void loadConfig(Config config, Keep item) {
        VodConfig.load(config, new Callback() {
            @Override
            public void success() {
                VideoActivity.start(getActivity(), item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
            }
        });
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.KEEP) getKeep(false);
    }

    @Override
    public void onItemClick(Keep item) {
        Config config = Config.find(item.getCid());
        if (config == null) CollectActivity.start(this, item.getVodName());
        else if (item.getCid() != VodConfig.getCid()) loadConfig(config, item);
        else VideoActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    @Override
    public void onItemDelete(Keep item) {
        item.delete();
        getKeep(false);
    }

    @Override
    public boolean onLongClick() {
        mAdapter.setDelete(true);
        return true;
    }

    @Override
    protected void onBackInvoked() {
        if (mAdapter.isDelete()) mAdapter.setDelete(false);
        else super.onBackInvoked();
    }
}

package com.fongmi.android.tv.ui.dialog;

import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.DialogEpisodeListBinding;
import com.fongmi.android.tv.ui.adapter.EpisodeAdapter;

import java.util.List;

public final class EpisodeListDialog extends BaseSideSheetDialog implements EpisodeAdapter.OnClickListener {

    private static final String TAG = "episode_list";

    private DialogEpisodeListBinding binding;
    private EpisodeAdapter adapter;

    public static boolean show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!PlaybackDialog.usesSideSheet(activity) || manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return false;
        new EpisodeListDialog().showNow(manager, TAG);
        return true;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogEpisodeListBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getWidth(View host) {
        return ListSheetWidth.get(host, binding.getRoot(), index -> adapter.getLabel(adapter.getItems().get(index)));
    }

    @Override
    protected void initView() {
        List<Episode> items = ((Listener) requireActivity()).getPlaybackEpisodes();
        if (items.isEmpty()) {
            dismissAllowingStateLoss();
            return;
        }
        adapter = new EpisodeAdapter(this, true);
        adapter.addAll(items);
        binding.getRoot().setItemAnimator(null);
        binding.getRoot().setHasFixedSize(true);
        binding.getRoot().setAdapter(adapter);
        binding.getRoot().setSelectedPosition(adapter.getPosition());
        OneShotPreDrawListener.add(binding.getRoot(), binding.getRoot()::requestFocus);
    }

    @Override
    public void onItemClick(Episode item) {
        Listener listener = (Listener) requireActivity();
        List<Episode> episodes = listener.getPlaybackEpisodes();
        int position = episodes.indexOf(item);
        dismiss();
        if (position >= 0) listener.onItemClick(episodes.get(position));
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (getActivity() instanceof Listener listener) listener.onEpisodeListCancelled();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    public interface Listener extends EpisodeAdapter.OnClickListener {

        List<Episode> getPlaybackEpisodes();

        void onEpisodeListCancelled();
    }
}

package com.fongmi.android.tv.ui.adapter;

import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ItemFullscreenControlBinding;
import com.fongmi.android.tv.databinding.ViewFullscreenControlEditorBinding;
import com.fongmi.android.tv.setting.FullscreenControlLayout.Entry;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Util;

import java.util.List;
import java.util.function.Consumer;

public final class FullscreenControlAdapter extends RecyclerView.Adapter<FullscreenControlAdapter.ViewHolder> {

    private static final Object SORT_STATE = new Object();
    private static final Object MODE_STATE = new Object();
    private static final ConcatAdapter.Config LIST_CONFIG = new ConcatAdapter.Config.Builder().setStableIdMode(ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS).build();

    private final ViewFullscreenControlEditorBinding binding;
    private final FullscreenControlsView controls;
    private final ModeAdapter modeAdapter;
    private final ItemTouchHelper touchHelper = new ItemTouchHelper(new ControlDrag());
    private final boolean remote = Util.isLeanback();
    private List<Entry> entries;
    private boolean dragChanged;
    private Entry moving;
    private int originalPosition;
    private Consumer<Boolean> sortListener;

    public FullscreenControlAdapter(ViewFullscreenControlEditorBinding binding, FullscreenControlsView controls) {
        this.binding = binding;
        this.controls = controls;
        this.modeAdapter = new ModeAdapter(controls.isIconMode());
        this.entries = controls.getEntries();
        setHasStableIds(true);
        binding.shortcuts.setAdapter(new ConcatAdapter(LIST_CONFIG, modeAdapter, this));
        if (!remote) touchHelper.attachToRecyclerView(binding.shortcuts);
        controls.setLayoutListener(this::updateEntries);
        controls.setIconModeListener(modeAdapter::updateMode);
    }

    public void setSortListener(Consumer<Boolean> listener) {
        sortListener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ViewHolder holder = createRow(parent);
        holder.bindMoveControls();
        return holder;
    }

    private ViewHolder createRow(ViewGroup parent) {
        return new ViewHolder(ItemFullscreenControlBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Entry entry = entries.get(position);
        holder.binding.label.setText(entry.label());
        holder.binding.toggle.setContentDescription(holder.binding.label.getText());
        holder.bindToggle(entry.visible(), checked -> setVisible(holder, checked));
        if (remote) {
            holder.binding.reorder.setContentDescription(holder.itemView.getContext().getString(R.string.control_reorder, entry.label()));
            bindSortState(holder, entry);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.contains(SORT_STATE)) bindSortState(holder, entries.get(position));
        else onBindViewHolder(holder, position);
    }

    private void bindSortState(ViewHolder holder, Entry entry) {
        boolean selected = entry.equals(moving);
        holder.itemView.setSelected(selected);
        holder.binding.reorder.setImageResource(selected ? R.drawable.ic_translation_move : R.drawable.ic_control_drag);
        ViewCompat.setStateDescription(holder.binding.reorder, selected ? holder.itemView.getContext().getString(R.string.control_reordering) : null);
    }

    @Override
    public long getItemId(int position) {
        return entries.get(position).viewId();
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    public void reset() {
        finishSorting(false);
        dragChanged = false;
        controls.resetLayout();
        controls.setIconMode(false);
        updateEntries(controls.getEntries());
    }

    private void updateEntries(List<Entry> layout) {
        finishSorting(false);
        if (entries.equals(layout)) return;
        DiffUtil.DiffResult diff = calculateDiff(layout);
        entries = layout;
        dragChanged = false;
        diff.dispatchUpdatesTo(this);
    }

    private DiffUtil.DiffResult calculateDiff(List<Entry> next) {
        List<Entry> previous = entries;
        return DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return previous.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).key().equals(next.get(newPosition).key());
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).equals(next.get(newPosition));
            }
        });
    }

    public void release() {
        controls.setLayoutListener(null);
        controls.setIconModeListener(null);
        finishSorting(false);
        finishDrag();
        touchHelper.attachToRecyclerView(null);
        binding.shortcuts.setAdapter(null);
        sortListener = null;
    }

    private void setVisible(ViewHolder holder, boolean visible) {
        finishSorting(false);
        int position = holder.getBindingAdapterPosition();
        if (position == RecyclerView.NO_POSITION) return;
        entries.set(position, entries.get(position).withVisibility(visible));
        saveLayout();
    }

    private boolean moveItem(int from, int to) {
        if (from < 0 || from >= entries.size() || to < 0 || to >= entries.size() || from == to) return false;
        entries.add(to, entries.remove(from));
        notifyItemMoved(from, to);
        return true;
    }

    private void onReorder(ViewHolder holder) {
        int position = holder.getBindingAdapterPosition();
        if (position == RecyclerView.NO_POSITION) return;
        Entry entry = entries.get(position);
        if (moving != null) {
            if (entry.equals(moving)) finishSorting(true);
            return;
        }
        originalPosition = position;
        moving = entry;
        holder.binding.reorder.requestFocus();
        notifyItemChanged(position, SORT_STATE);
        if (sortListener != null) sortListener.accept(true);
    }

    public boolean isSorting() {
        return moving != null;
    }

    public void moveSelection(int offset) {
        int from = entries.indexOf(moving);
        int to = from + offset;
        if (moveItem(from, to)) scrollToEntry(to);
    }

    public void finishSorting(boolean save) {
        if (moving == null) return;
        int position = entries.indexOf(moving);
        moving = null;
        if (!save && moveItem(position, originalPosition)) {
            position = originalPosition;
            scrollToEntry(position);
        }
        if (position != RecyclerView.NO_POSITION) notifyItemChanged(position, SORT_STATE);
        if (sortListener != null) sortListener.accept(false);
        if (save) saveLayout();
    }

    private void scrollToEntry(int position) {
        binding.shortcuts.scrollToPosition(modeAdapter.getItemCount() + position);
    }

    private boolean moveBy(ViewHolder holder, int offset) {
        int position = holder.getBindingAdapterPosition();
        if (!moveItem(position, position + offset)) return false;
        saveLayout();
        return true;
    }

    private void finishDrag() {
        if (dragChanged) saveLayout();
    }

    private void saveLayout() {
        dragChanged = false;
        controls.saveLayout(entries);
    }

    private final class ModeAdapter extends RecyclerView.Adapter<ViewHolder> {

        private boolean iconMode;

        ModeAdapter(boolean iconMode) {
            this.iconMode = iconMode;
            setHasStableIds(true);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ViewHolder holder = createRow(parent);
            holder.binding.reorder.setVisibility(View.INVISIBLE);
            holder.binding.label.setText(R.string.control_mode_shortcuts);
            holder.binding.toggle.setContentDescription(holder.binding.label.getText());
            holder.binding.toggle.setFocusable(true);
            holder.binding.toggle.setSaveEnabled(false);
            if (remote) holder.binding.toggle.setOnKeyListener((view, key, event) -> key == KeyEvent.KEYCODE_DPAD_UP && event.hasNoModifiers() && event.getRepeatCount() > 0);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            holder.bindToggle(iconMode, this::setMode);
        }

        @Override
        public long getItemId(int position) {
            return Long.MIN_VALUE;
        }

        @Override
        public int getItemCount() {
            return 1;
        }

        private void setMode(boolean checked) {
            iconMode = checked;
            controls.setIconMode(checked);
        }

        private void updateMode() {
            boolean checked = controls.isIconMode();
            if (iconMode == checked) return;
            iconMode = checked;
            notifyItemChanged(0, MODE_STATE);
        }
    }

    final class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemFullscreenControlBinding binding;

        ViewHolder(ItemFullscreenControlBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            binding.getRoot().setOnClickListener(view -> binding.toggle.toggle());
        }

        private void bindToggle(boolean checked, Consumer<Boolean> listener) {
            binding.toggle.setOnCheckedChangeListener(null);
            binding.toggle.setChecked(checked);
            binding.toggle.setOnCheckedChangeListener((view, value) -> listener.accept(value));
        }

        private void bindMoveControls() {
            if (remote) bindRemoteControls();
            else bindMobileControls();
        }

        private void bindMobileControls() {
            View toggle = binding.toggle;
            toggle.setOnKeyListener((view, key, event) -> onMoveKey(event));
            ViewCompat.addAccessibilityAction(toggle, toggle.getContext().getString(R.string.control_move_up), (view, args) -> moveBy(this, -1));
            ViewCompat.addAccessibilityAction(toggle, toggle.getContext().getString(R.string.control_move_down), (view, args) -> moveBy(this, 1));
        }

        private void bindRemoteControls() {
            binding.reorder.setFocusableInTouchMode(true);
            binding.reorder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            binding.reorder.setOnClickListener(view -> onReorder(this));
            binding.reorder.setOnKeyListener((view, key, event) -> focusSibling(event, binding.toggle, true));
            binding.toggle.setOnKeyListener((view, key, event) -> focusSibling(event, binding.reorder, false));
        }

        private boolean focusSibling(KeyEvent event, View sibling, boolean towardEnd) {
            if (!event.hasNoModifiers() || (!KeyUtil.isLeftKey(event) && !KeyUtil.isRightKey(event))) return false;
            boolean endKey = KeyUtil.isRightKey(event) != (itemView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
            if (KeyUtil.isActionDown(event) && endKey == towardEnd) sibling.requestFocus();
            return true;
        }

        private boolean onMoveKey(KeyEvent event) {
            if (!KeyUtil.isActionDown(event)) return false;
            if (KeyUtil.isLeftKey(event)) moveBy(this, -1);
            else if (KeyUtil.isRightKey(event)) moveBy(this, 1);
            else return false;
            return true;
        }
    }

    private final class ControlDrag extends ItemTouchHelper.SimpleCallback {

        ControlDrag() {
            super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public int getDragDirs(@NonNull RecyclerView recycler, @NonNull RecyclerView.ViewHolder holder) {
            return holder.getBindingAdapter() == FullscreenControlAdapter.this ? super.getDragDirs(recycler, holder) : 0;
        }

        @Override
        public boolean canDropOver(@NonNull RecyclerView recycler, @NonNull RecyclerView.ViewHolder holder, @NonNull RecyclerView.ViewHolder target) {
            return target.getBindingAdapter() == FullscreenControlAdapter.this;
        }

        @Override
        public boolean onMove(@NonNull RecyclerView recycler, @NonNull RecyclerView.ViewHolder item, @NonNull RecyclerView.ViewHolder target) {
            if (!moveItem(item.getBindingAdapterPosition(), target.getBindingAdapterPosition())) return false;
            dragChanged = true;
            return true;
        }

        @Override
        public void onSelectedChanged(@Nullable RecyclerView.ViewHolder holder, int actionState) {
            super.onSelectedChanged(holder, actionState);
            if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) finishDrag();
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
        }
    }
}

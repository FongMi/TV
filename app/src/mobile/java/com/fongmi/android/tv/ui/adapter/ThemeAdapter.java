package com.fongmi.android.tv.ui.adapter;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.databinding.AdapterThemeBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.setting.ThemePalette;
import com.github.bassaer.library.MDColor;
import com.google.android.material.color.MaterialColors;

import java.util.List;

public class ThemeAdapter extends RecyclerView.Adapter<ThemeAdapter.ViewHolder> {

    private static final double MIN_ICON_CONTRAST = 3.0;

    private final OnClickListener listener;
    private final ThemePalette[] colors = ThemePalette.values();
    private int selected;

    public ThemeAdapter(OnClickListener listener, int selected) {
        this.listener = listener;
        this.selected = selected;
    }

    public interface OnClickListener {

        void onItemClick(int color);
    }

    public void setSelected(int color) {
        int previous = selected;
        selected = color;
        for (int i = 0; i < colors.length; i++) if (colors[i].getSeed() == previous || colors[i].getSeed() == color) notifyItemChanged(i, Boolean.TRUE);
    }

    @Override
    public int getItemCount() {
        return colors.length;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterThemeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ThemePalette option = colors[position];
        int color = option.getSeed();
        bindSwatch(holder.binding, color);
        bindSelection(holder.binding, color);
        View row = holder.binding.getRoot();
        row.setContentDescription(row.getResources().getText(option.getLabel()));
        row.setOnClickListener(v -> listener.onItemClick(color));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(Boolean.TRUE::equals)) bindSelection(holder.binding, colors[position].getSeed());
        else onBindViewHolder(holder, position);
    }

    private void bindSelection(AdapterThemeBinding binding, int color) {
        boolean checked = selected == color;
        binding.getRoot().setSelected(checked);
        binding.check.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
    }

    private void bindSwatch(AdapterThemeBinding binding, int color) {
        int swatch = getSwatchColor(binding.circle, color);
        binding.circle.setBackground(getCircle(swatch));
        int tint = ColorUtils.calculateContrast(Color.WHITE, swatch) < MIN_ICON_CONTRAST ? Color.BLACK : Color.WHITE;
        binding.check.setImageTintList(ColorStateList.valueOf(tint));
    }

    private int getSwatchColor(View view, int color) {
        if (color == -1) return MDColor.GREY_500;
        if (color != 0) return color;
        int wallColor = Setting.getWallColor();
        return wallColor != 0 ? wallColor : MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainerHigh);
    }

    private GradientDrawable getCircle(int color) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        return circle;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterThemeBinding binding;

        ViewHolder(@NonNull AdapterThemeBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

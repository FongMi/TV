package com.fongmi.android.tv.ui.dialog;

import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;

import java.util.function.IntFunction;

final class ListSheetWidth {

    private ListSheetWidth() {
    }

    static int get(View host, RecyclerView list, IntFunction<CharSequence> label) {
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        int width = minimum(list);
        int max = host.getWidth() / 3;
        if (width >= max || adapter == null || adapter.getItemCount() == 0) return Math.min(width, max);
        View row = adapter.createViewHolder(list, adapter.getItemViewType(0)).itemView;
        TextView text = row.findViewById(R.id.text);
        int insets = insets(list, row, text);
        for (int i = 0; i < adapter.getItemCount() && width < max; i++) width = Math.max(width, measure(text, label.apply(i)) + insets);
        return Math.min(width, max);
    }

    static int get(View host, ViewGroup rows) {
        int width = minimum(rows);
        int max = host.getWidth() / 3;
        for (int i = 0; i < rows.getChildCount() && width < max; i++) {
            View row = rows.getChildAt(i);
            TextView text = row.findViewById(R.id.text);
            width = Math.max(width, measure(text, text.getText()) + insets(rows, row, text));
        }
        return Math.min(width, max);
    }

    static <T extends RecyclerView.ViewHolder> int getRowWidth(RecyclerView list, RecyclerView.Adapter<T> adapter, int limit) {
        int width = Math.min(minimum(list), limit);
        if (width == limit || adapter.getItemCount() == 0) return width;
        T holder = adapter.createViewHolder(list, adapter.getItemViewType(0));
        View row = holder.itemView;
        int padding = list.getPaddingStart() + list.getPaddingEnd();
        for (int i = 0; i < adapter.getItemCount() && width < limit; i++) {
            adapter.onBindViewHolder(holder, i);
            row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            width = Math.max(width, row.getMeasuredWidth() + padding);
        }
        return Math.min(width, limit);
    }

    private static int minimum(View view) {
        return view.getResources().getDimensionPixelSize(R.dimen.list_sheet_min_width);
    }

    private static int insets(ViewGroup list, View row, TextView text) {
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
        int padding = row == text ? 0 : row.getPaddingStart() + row.getPaddingEnd();
        return padding + list.getPaddingStart() + list.getPaddingEnd() + text.getCompoundPaddingStart() + text.getCompoundPaddingEnd() + params.getMarginStart() + params.getMarginEnd();
    }

    private static int measure(TextView text, CharSequence label) {
        return label == null ? 0 : (int) Math.ceil(Layout.getDesiredWidth(label, text.getPaint()));
    }
}

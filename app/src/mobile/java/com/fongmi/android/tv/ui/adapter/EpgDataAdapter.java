package com.fongmi.android.tv.ui.adapter;

import com.fongmi.android.tv.bean.EpgData;

public class EpgDataAdapter extends BaseEpgDataAdapter {

    public EpgDataAdapter(OnClickListener listener) {
        super(listener::onItemClick);
    }

    public interface OnClickListener {

        void onItemClick(EpgData item);
    }
}

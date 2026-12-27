package com.fongmi.android.tv.ui.dialog;

abstract class BaseListSheetDialog extends BaseBottomSheetDialog {

    @Override
    protected final boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected final boolean fillsMaxHeight() {
        return false;
    }
}

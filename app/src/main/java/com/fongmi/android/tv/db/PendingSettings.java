package com.fongmi.android.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity
public record PendingSettings(@PrimaryKey int position, @NonNull byte[] data) {
}

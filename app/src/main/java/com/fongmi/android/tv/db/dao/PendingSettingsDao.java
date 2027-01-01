package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.fongmi.android.tv.db.PendingSettings;

import java.util.List;

@Dao
public interface PendingSettingsDao {

    @Insert
    void insert(List<PendingSettings> settings);

    @Query("SELECT * FROM PendingSettings WHERE position >= 0 ORDER BY position")
    List<PendingSettings> findAll();

    @Query("DELETE FROM PendingSettings WHERE position >= 0")
    void clear();

    @Query("SELECT data FROM PendingSettings WHERE position = -1")
    byte[] installation();

    @Query("DELETE FROM PendingSettings WHERE position = -1")
    void clearInstallation();
}

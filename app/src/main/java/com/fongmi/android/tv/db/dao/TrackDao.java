package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.fongmi.android.tv.bean.Track;

import java.util.List;

@Dao
public abstract class TrackDao extends BaseDao<Track> {

    @Query("SELECT * FROM Track WHERE `key` = :key")
    public abstract List<Track> find(String key);

    @Query("SELECT * FROM Track WHERE `key` = :key AND `type` = :type AND `role` = :role LIMIT 1")
    public abstract Track find(String key, int type, int role);

    @Query("SELECT * FROM Track ORDER BY `key`, `type`, `role`")
    public abstract List<Track> findAll();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract Long insert(Track item);

    @Query("UPDATE OR IGNORE Track SET `key` = :newKey WHERE `key` = :oldKey")
    public abstract void move(String oldKey, String newKey);

    @Query("DELETE FROM Track WHERE `key` = :key")
    public abstract void delete(String key);

    @Query("DELETE FROM Track WHERE `key` = :key AND `type` = :type AND `role` = :role")
    public abstract void delete(String key, int type, int role);
}

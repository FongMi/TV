package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Query;

import com.fongmi.android.tv.bean.RecordDeletion;

import java.util.List;

@Dao
public abstract class RecordDeletionDao extends BaseDao<RecordDeletion> {

    @Query("SELECT * FROM RecordDeletion ORDER BY source, item, `key`")
    public abstract List<RecordDeletion> findAll();

    @Query("SELECT RecordDeletion.* FROM RecordDeletion INNER JOIN Config ON RecordDeletion.source = Config.url " +
            "WHERE Config.id = :cid AND Config.type = 0 AND RecordDeletion.item = :item AND RecordDeletion.`key` = :key")
    public abstract RecordDeletion find(int cid, int item, String key);

    @Query("INSERT OR REPLACE INTO RecordDeletion (source, item, `key`, time) VALUES (:source, :item, :key, " +
            "MAX(:time, COALESCE((SELECT time FROM RecordDeletion WHERE source = :source AND item = :item AND `key` = :key), 0)))")
    public abstract void remember(String source, int item, String key, long time);

    @Query("DELETE FROM RecordDeletion WHERE source = :source AND item = :item AND `key` = :key")
    public abstract void delete(String source, int item, String key);

    public void remember(RecordDeletion deletion) {
        remember(deletion.getSource(), deletion.getItem(), deletion.getKey(), deletion.getTime());
    }

    public void delete(RecordDeletion deletion) {
        delete(deletion.getSource(), deletion.getItem(), deletion.getKey());
    }
}

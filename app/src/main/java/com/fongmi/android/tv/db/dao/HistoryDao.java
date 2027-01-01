package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Transaction;

import com.fongmi.android.tv.bean.History;

import java.util.ArrayList;
import java.util.List;

@Dao
public abstract class HistoryDao extends BaseDao<History> {

    private static final int RECENT_LIMIT = 60;

    @Query("SELECT * FROM History")
    public abstract List<History> findAll();

    @Query("SELECT * FROM History WHERE cid = :cid AND createTime >= :createTime ORDER BY createTime DESC, `key` LIMIT :limit OFFSET :offset")
    protected abstract List<History> recent(int cid, long createTime, int limit, int offset);

    @Transaction
    public List<History> find(int cid, long createTime) {
        List<History> items = new ArrayList<>();
        for (int offset = 0; ; offset += RECENT_LIMIT) {
            List<History> page = recent(cid, createTime, RECENT_LIMIT, offset);
            for (History item : page) {
                if (items.stream().noneMatch(item::sameSeries)) items.add(item);
                if (items.size() == RECENT_LIMIT) return items;
            }
            if (page.size() < RECENT_LIMIT) return items;
        }
    }

    @Query("SELECT * FROM History WHERE cid = :cid")
    public abstract List<History> find(int cid);

    @Query("SELECT * FROM History WHERE cid = :cid AND `key` = :key")
    public abstract History find(int cid, String key);

    @Query("SELECT * FROM History WHERE cid = :cid AND vodName = :vodName ORDER BY createTime DESC, `key`")
    public abstract List<History> findByName(int cid, String vodName);

    @Query("DELETE FROM History WHERE cid = :cid AND `key` = :key")
    public abstract void delete(int cid, String key);

    @Query("DELETE FROM History WHERE cid = :cid")
    public abstract void delete(int cid);

    @Query("DELETE FROM History")
    public abstract void delete();
}

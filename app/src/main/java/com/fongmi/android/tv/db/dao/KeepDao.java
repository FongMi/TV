package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Embedded;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.KeepEpisode;
import com.fongmi.android.tv.bean.KeepUpdate;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Dao
public abstract class KeepDao extends BaseDao<Keep> {

    @Query("SELECT * FROM Keep")
    public abstract List<Keep> findAll();

    @Query("SELECT * FROM Keep WHERE type = 0 ORDER BY createTime DESC")
    public abstract List<Keep> getVod();

    @Query("SELECT * FROM Keep WHERE type = 0 AND cid = :cid")
    public abstract List<Keep> getVod(int cid);

    @Query("SELECT u.* FROM KeepUpdate u JOIN Keep k ON k.`key` = u.`key` AND k.createTime = u.createTime WHERE k.type = 0")
    public abstract List<KeepUpdate> getUpdates();

    @Query("SELECT u.* FROM KeepUpdate u JOIN Keep k ON k.`key` = u.`key` WHERE k.type = 0 AND k.cid = :cid")
    protected abstract List<KeepUpdate> getUpdates(int cid);

    @Query("SELECT COUNT(*) AS count, COALESCE(MAX(u.time), 0) AS time FROM KeepUpdate u JOIN Keep k ON k.`key` = u.`key` AND k.createTime = u.createTime WHERE k.type = 0 AND u.unread = 1")
    public abstract Unread getUnread();

    public record Unread(int count, long time) {
    }

    @Query("SELECT k.vodName AS name, u.season, u.number, u.part, u.time FROM KeepUpdate u JOIN Keep k ON k.`key` = u.`key` AND k.createTime = u.createTime WHERE k.type = 0 AND u.unread = 1 AND u.time > :after ORDER BY u.time, u.`key`")
    public abstract List<Notice> getNotices(long after);

    public record Notice(String name, @Embedded KeepEpisode episode, long time) {
    }

    @Query("SELECT * FROM KeepUpdate WHERE `key` = :key AND createTime = :createTime")
    public abstract KeepUpdate getUpdate(String key, long createTime);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void saveUpdate(KeepUpdate update);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void saveUpdates(List<KeepUpdate> updates);

    @Query("UPDATE OR REPLACE KeepUpdate SET `key` = :newKey, createTime = :newTime WHERE `key` = :oldKey AND createTime = :oldTime")
    public abstract void moveUpdate(String oldKey, long oldTime, String newKey, long newTime);

    @Query("UPDATE Keep SET skipCheck = :skip WHERE `key` = :key")
    protected abstract void setSkipCheck(String key, boolean skip);

    @Transaction
    public List<Keep> getFavorites() {
        return withUpdates(getVod(), getUpdates());
    }

    @Transaction
    public List<Keep> getFavorites(int cid) {
        return withUpdates(getVod(cid), getUpdates(cid));
    }

    private List<Keep> withUpdates(List<Keep> items, List<KeepUpdate> records) {
        Map<String, KeepUpdate> updates = records.stream().collect(Collectors.toMap(KeepUpdate::key, Function.identity()));
        for (Keep item : items) {
            KeepUpdate update = updates.get(item.getKey());
            if (update != null && update.createTime() == item.getCreateTime()) item.setUpdate(update);
        }
        return items;
    }

    @Transaction
    public KeepUpdate record(Keep item, KeepEpisode episode, long time, KeepUpdate.Source source) {
        Keep current = find(item.getCid(), item.getKey());
        if (current == null || current.getCreateTime() != item.getCreateTime()) return null;
        KeepUpdate previous = getUpdate(item.getKey(), item.getCreateTime());
        boolean skip = episode == null && previous == null;
        if (current.isSkipCheck() != skip) setSkipCheck(item.getKey(), skip);
        if (episode == null) return null;
        KeepUpdate update = previous == null ? KeepUpdate.create(item, episode, time, source) : previous.next(episode, time, source);
        if (update == null) return null;
        saveUpdate(update);
        return update.isSameUpdate(previous) ? null : update;
    }

    @Query("SELECT * FROM Keep WHERE type = 1 ORDER BY createTime DESC")
    public abstract List<Keep> getLive();

    @Query("SELECT * FROM Keep WHERE type = 0 AND cid = :cid AND `key` = :key")
    public abstract Keep find(int cid, String key);

    @Query("SELECT * FROM Keep WHERE type = 1 AND `key` = :key")
    public abstract Keep find(String key);

    @Query("DELETE FROM Keep WHERE type = 1 AND `key` = :key")
    public abstract void delete(String key);

    @Query("DELETE FROM Keep WHERE type = 0 AND cid = :cid AND `key` = :key")
    public abstract void delete(int cid, String key);

    @Query("DELETE FROM Keep WHERE type = 0 AND cid = :cid")
    public abstract void delete(int cid);

    @Query("DELETE FROM Keep WHERE type = 0")
    public abstract void delete();
}

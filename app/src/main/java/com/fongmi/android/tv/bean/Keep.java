package com.fongmi.android.tv.bean;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.fongmi.android.tv.KeepNotification;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.db.dao.KeepDao;
import com.fongmi.android.tv.impl.Diffable;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.gson.annotations.SerializedName;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Entity
public class Keep implements Diffable<Keep> {

    @NonNull
    @PrimaryKey
    @SerializedName("key")
    private String key;
    @SerializedName("siteName")
    private String siteName;
    @SerializedName("vodName")
    private String vodName;
    @SerializedName("vodPic")
    private String vodPic;
    @SerializedName("createTime")
    private long createTime;
    @SerializedName("type")
    private int type;
    @SerializedName("cid")
    private int cid;
    @ColumnInfo(defaultValue = "0")
    private transient boolean skipCheck;
    private transient KeepUpdate update;

    public static Keep find(String key) {
        return find(VodConfig.getCid(), key);
    }

    public static Keep find(int cid, String key) {
        return AppDatabase.get().getKeepDao().find(cid, key);
    }

    public static boolean exist(String key) {
        return AppDatabase.get().getKeepDao().find(key) != null;
    }

    public static boolean isLiveFavorite(Channel channel) {
        return channel.isFavorite(Keep::exist);
    }

    public static void saveLiveFavorite(Channel channel) {
        Keep keep = new Keep();
        keep.setKey(channel.getSelectionKey());
        keep.setType(1);
        keep.save();
    }

    public static void deleteLiveFavorite(Channel channel) {
        delete(channel.getSelectionKey());
        String legacy = channel.getLegacyFavoriteKey();
        if (legacy != null) delete(legacy);
    }

    public static void deleteAll() {
        AppDatabase db = AppDatabase.get();
        boolean removed = db.runInTransaction(() -> {
            boolean recorded = RecordDeletion.rememberKeep(db, db.getKeepDao().getVod());
            db.getKeepDao().delete();
            return recorded;
        });
        if (removed) WebDavSync.onRecordDeletion(BackupSync.KEEP);
        KeepNotification.cancelIfRead();
    }

    public static void delete(String key) {
        AppDatabase.get().getKeepDao().delete(key);
    }

    public static List<Keep> getVod() {
        return AppDatabase.get().getKeepDao().getVod();
    }

    public static List<Keep> getFavorites() {
        List<Keep> items = AppDatabase.get().getKeepDao().getFavorites();
        if (Setting.isKeepRecent()) items.sort(Comparator.comparingLong(Keep::getUpdateTime).reversed());
        return items;
    }

    public static KeepDao.Unread getUnread() {
        return Setting.isKeepNotify() ? AppDatabase.get().getKeepDao().getUnread() : new KeepDao.Unread(0, 0);
    }

    public static List<Keep> getCheckList(int cid) {
        return getCheckList(cid, false);
    }

    public static List<Keep> getCheckList(int cid, boolean manual) {
        KeepDao dao = AppDatabase.get().getKeepDao();
        List<Keep> items = manual ? dao.getVod(cid) : dao.getFavorites(cid);
        long now = System.currentTimeMillis();
        return items.stream().filter(item -> item.canCheck() && (manual || item.shouldCheck(now))).toList();
    }

    public boolean shouldCheck(long now) {
        return update == null ? !skipCheck : update.shouldCheck(now);
    }

    public static List<Keep> getLive() {
        return AppDatabase.get().getKeepDao().getLive();
    }

    public static void replace(String oldKey, String newKey) {
        if (oldKey.equals(newKey)) return;
        AppDatabase db = AppDatabase.get();
        if (db.runInTransaction(() -> replace(db, oldKey, newKey))) WebDavSync.onLocalChange(BackupSync.KEEP);
    }

    private static boolean replace(AppDatabase db, String oldKey, String newKey) {
        KeepDao dao = db.getKeepDao();
        Keep keep = dao.find(VodConfig.getCid(), oldKey);
        if (keep == null) return false;
        long oldTime = keep.getCreateTime();
        RecordDeletion.rememberKeep(db, List.of(keep));
        keep.setKey(newKey);
        keep.saveVod(db);
        dao.moveUpdate(oldKey, oldTime, newKey, keep.getCreateTime());
        dao.delete(keep.getCid(), oldKey);
        return true;
    }

    @NonNull
    public String getKey() {
        return key;
    }

    public void setKey(@NonNull String key) {
        this.key = key;
    }

    public String getSiteName() {
        return siteName;
    }

    public void setSiteName(String siteName) {
        this.siteName = siteName;
    }

    public String getVodName() {
        return vodName;
    }

    public void setVodName(String vodName) {
        this.vodName = vodName;
    }

    public String getVodPic() {
        return vodPic;
    }

    public void setVodPic(String vodPic) {
        this.vodPic = vodPic;
    }

    public long getCreateTime() {
        return createTime;
    }

    public void setCreateTime(long createTime) {
        this.createTime = createTime;
    }

    public int getType() {
        return type;
    }

    public void setType(int type) {
        this.type = type;
    }

    public int getCid() {
        return cid;
    }

    public void setCid(int cid) {
        this.cid = cid;
    }

    public boolean isSkipCheck() {
        return skipCheck;
    }

    public void setSkipCheck(boolean skipCheck) {
        this.skipCheck = skipCheck;
    }

    public KeepUpdate getUpdate() {
        return update;
    }

    public void setUpdate(KeepUpdate update) {
        this.update = update;
    }

    public long getUpdateTime() {
        return update == null ? 0 : update.time();
    }

    public String getUpdateLabel() {
        if (update == null) return "";
        return update.unread() ? ResUtil.getString(R.string.keep_new, update.getLabel()) : update.getLabel();
    }

    public String getSiteKey() {
        return getKey().split(AppDatabase.SYMBOL)[0];
    }

    public String getVodId() {
        return getKey().split(AppDatabase.SYMBOL)[1];
    }

    public boolean canCheck() {
        String[] parts = getKey().split(AppDatabase.SYMBOL);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty()) return false;
        return parts[2].equals(String.valueOf(cid)) && !SiteApi.LOCAL.equals(parts[0]) && !SiteApi.PUSH.equals(parts[0]);
    }

    public Keep cid(int cid) {
        setKey(getSiteKey().concat(AppDatabase.SYMBOL).concat(getVodId()).concat(AppDatabase.SYMBOL) + cid);
        setCid(cid);
        return this;
    }

    public void save() {
        AppDatabase db = AppDatabase.get();
        if (type != 0) {
            db.getKeepDao().insertOrUpdate(this);
            return;
        }
        db.runInTransaction(() -> saveVod(db));
        WebDavSync.onLocalChange(BackupSync.KEEP);
    }

    private void saveVod(AppDatabase db) {
        RecordDeletion deletion = RecordDeletion.find(db, BackupSync.KEEP, cid, key);
        if (deletion != null) {
            if (createTime <= deletion.getTime()) createTime = deletion.getTime() + 1;
            db.getRecordDeletionDao().delete(deletion);
        }
        db.getKeepDao().insertOrUpdate(this);
    }

    public Keep delete() {
        AppDatabase db = AppDatabase.get();
        boolean removed = db.runInTransaction(() -> {
            Keep current = db.getKeepDao().find(cid, key);
            if (current == null) return false;
            boolean recorded = RecordDeletion.rememberKeep(db, List.of(current));
            db.getKeepDao().delete(cid, key);
            return recorded;
        });
        if (removed) WebDavSync.onRecordDeletion(BackupSync.KEEP);
        KeepNotification.cancelIfRead();
        return this;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Keep it)) return false;
        return Objects.equals(getKey(), it.getKey());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getKey());
    }

    @Override
    public boolean isSameItem(Keep other) {
        return equals(other);
    }

    @Override
    public boolean isSameContent(Keep other) {
        if (getCreateTime() != other.getCreateTime() || !Objects.equals(getVodName(), other.getVodName()) || !Objects.equals(getVodPic(), other.getVodPic())) return false;
        return update == null ? other.update == null : update.isSameUpdate(other.update);
    }
}

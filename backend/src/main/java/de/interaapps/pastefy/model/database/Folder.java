package de.interaapps.pastefy.model.database;

import org.javawebstack.orm.Model;
import org.javawebstack.orm.Repo;
import org.javawebstack.orm.annotation.*;
import org.javawebstack.orm.query.Query;
import org.javawebstack.webutils.util.RandomUtil;

import java.sql.Timestamp;
import java.util.List;

@Dates
@Table("folder")
public class Folder extends Model {
    @Column
    private int id;

    @Column(size = 8)
    private String key;

    @Column
    @Searchable
    private String name = "";

    @Column(size = 8)
    @Filterable
    public String userId;

    @Column
    @Searchable
    @Filterable
    private String parent;

    @Column
    @Searchable
    public Timestamp createdAt;

    @Column
    public Timestamp updatedAt;

    public Folder() {
        key = RandomUtil.string(8);
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getKey() {
        return key;
    }

    public List<Paste> getPastes(boolean showPrivatePastes) {
        return getPastes(showPrivatePastes, true);
    }

    /**
     * @param showUnlistedPastes false for visitors other than the folder's owner and admins: an Unlisted paste is
     *                           only for people who have its link, so a folder doesn't list it to them
     */
    public List<Paste> getPastes(boolean showPrivatePastes, boolean showUnlistedPastes) {
        Query<Paste> query = Repo.get(Paste.class).where("folder", key).order("updated_at", true);

        if (!showUnlistedPastes)
            query.where("visibility", Paste.Visibility.PUBLIC);
        else if (!showPrivatePastes)
            query.where("visibility", "!=", Paste.Visibility.PRIVATE);
        else
            // An admin can file someone else's paste here; its private pastes stay hidden from the folder's owner
            query.and(q -> q.where("visibility", "!=", Paste.Visibility.PRIVATE).orWhere("userId", userId));

        return query.all();
    }

    public List<Paste> getPastes() {
        return getPastes(false);
    }

    public List<Folder> getFolders() {
        return Repo.get(Folder.class).where("parent", key).order("updated_at", true).all();
    }

    private boolean ownsPaste(Paste paste) {
        return userId != null && userId.equals(paste.getUserId());
    }

    /**
     * Deletes the folder and its subfolders. The folder owner's pastes in them are deleted, private ones included
     * (upstream skipped private pastes and left them pointing at the deleted folder). Other people's pastes, filed here
     * by an admin, are taken out of the folder and kept.
     */
    public void delete() {
        Repo.get(Paste.class).where("folder", key).all().forEach(paste -> {
            if (ownsPaste(paste)) {
                paste.delete();
            } else {
                paste.setFolder((String) null);
                paste.save();
            }
        });
        getFolders().forEach(folder -> folder.delete());
        super.delete();
    }

    /** What delete() would do, counted over this folder and its subfolders, for the confirmation dialog. */
    public static class DeleteSummary {
        public int deletedPastes;
        public int keptPastes;
        public int subfolders;
    }

    public DeleteSummary deleteSummary() {
        DeleteSummary summary = new DeleteSummary();
        addToSummary(summary);
        return summary;
    }

    private void addToSummary(DeleteSummary summary) {
        Repo.get(Paste.class).where("folder", key).all().forEach(paste -> {
            if (ownsPaste(paste)) summary.deletedPastes++;
            else summary.keptPastes++;
        });
        getFolders().forEach(child -> {
            summary.subfolders++;
            child.addToSummary(summary);
        });
    }

    public Folder getParent() {
        return Repo.get(getClass()).where("key", parent).first();
    }

    public void setParent(String parent) {
        this.parent = parent;
    }

    public void setParent(Folder parent) {
        this.parent = parent.key;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}

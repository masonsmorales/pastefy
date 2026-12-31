package de.interaapps.pastefy.model.elastic;

import co.elastic.clients.json.JsonData;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.model.database.Paste;
import de.interaapps.pastefy.model.database.User;
import org.javawebstack.orm.Repo;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ElasticPaste {
    public int id;
    public String key;
    public String title;
    public String content;
    public String userId;
    public String forkedFrom;
    public boolean encrypted = false;
    public String folder;
    public Paste.Type type = Paste.Type.PASTE;
    public Paste.Visibility visibility;
    public Timestamp expireAt = null;
    public Timestamp createdAt;
    public Timestamp updatedAt;
    public Paste.StorageType storageType = Paste.StorageType.DATABASE;
    public Integer version = 0;
    public Integer engagementScore = 0;
    public String[] tags = {};
    public Integer starCount = 0;
    public String[] starredBy = {};

    public ElasticUser user;

    public static ElasticPaste fromPaste(Paste paste) {
        ElasticPaste elasticPaste = new ElasticPaste();
        elasticPaste.id = paste.getId();
        elasticPaste.key = paste.getKey();
        elasticPaste.title = paste.getTitle();
        elasticPaste.content = paste.getContent(false);
        elasticPaste.userId = paste.getUserId();
        elasticPaste.forkedFrom = paste.getForkedFrom();
        elasticPaste.encrypted = paste.isEncrypted();
        elasticPaste.folder = paste.getFolderId();
        elasticPaste.type = paste.getType();
        elasticPaste.visibility = paste.getVisibility();
        elasticPaste.expireAt = paste.expireAt;
        elasticPaste.createdAt = paste.createdAt;
        elasticPaste.updatedAt = paste.updatedAt;
        elasticPaste.storageType = paste.getStorageType();
        elasticPaste.version = paste.getVersion();
        elasticPaste.tags = paste.getTags().toArray(new String[0]);

        elasticPaste.starCount = paste.getStarCounts();
        elasticPaste.starredBy = paste.getStarUsers().stream().map(u -> u.userId).toArray(String[]::new);
        elasticPaste.engagementScore = paste.getEngagementScore();

        if (paste.getUserId() != null) {
            User user1 = paste.getUser();
            if (user1 != null) {
                elasticPaste.user = ElasticUser.fromUser(user1);
            }
        }

        return elasticPaste;
    }

    /**
     * Indexes the paste. Only a successful index marks it as indexed, and only while it's still the version that was
     * indexed, so a failed or out-of-date index leaves it for {@link #retryPending()}. Returns whether it worked.
     */
    public static boolean store(Paste paste) {
        if (!Pastefy.getInstance().isElasticsearchEnabled()) return false;
        Integer version = paste.getVersion();
        try {
            Pastefy.getInstance()
                    .getElasticsearchClient()
                    .index(i -> i
                            .index("pastefy_pastes")
                            .id(String.valueOf(paste.getId()))
                            .document(ElasticPaste.fromPaste(paste))
                    );
        } catch (Exception e) {
            System.err.println("ELASTIC: indexing paste " + paste.getId() + " failed, will retry: " + e.getMessage());
            return false;
        }
        paste.setIndexedInElastic(true);
        Map<String, Object> update = new HashMap<>();
        update.put("indexed_in_elastic", true);
        var query = Repo.get(Paste.class).where("id", paste.getId());
        if (version != null) query = query.where("version", version);
        query.update(update);
        return true;
    }

    public static void delete(Paste paste) {
        delete(paste.getId());
    }

    /** Removes a paste from the index; a failure is kept and retried, since the paste row is gone. */
    public static boolean delete(int pasteId) {
        if (!Pastefy.getInstance().isElasticsearchEnabled()) return false;
        if (removeFromIndex(pasteId)) return true;
        de.interaapps.pastefy.model.database.ElasticPendingDelete pending = new de.interaapps.pastefy.model.database.ElasticPendingDelete();
        pending.pasteId = pasteId;
        pending.save();
        return false;
    }

    private static boolean removeFromIndex(int pasteId) {
        try {
            Pastefy.getInstance()
                    .getElasticsearchClient()
                    .delete(d -> d
                        .index("pastefy_pastes")
                        .id(String.valueOf(pasteId))
                    );
            return true;
        } catch (co.elastic.clients.elasticsearch._types.ElasticsearchException e) {
            // Not in the index is what a delete wants
            if (e.status() == 404) return true;
            System.err.println("ELASTIC: removing paste " + pasteId + " failed, will retry: " + e.getMessage());
            return false;
        } catch (Exception e) {
            System.err.println("ELASTIC: removing paste " + pasteId + " failed, will retry: " + e.getMessage());
            return false;
        }
    }

    /**
     * Retries failed deletes, then reindexes pastes that changed but aren't marked indexed (a failed index, or one
     * still waiting). Pastes changed in the last minute are left to their own index call.
     */
    public static void retryPending() {
        if (!Pastefy.getInstance().isElasticsearchEnabled()) return;
        Repo.get(de.interaapps.pastefy.model.database.ElasticPendingDelete.class).query().limit(500).all().forEach(pending -> {
            if (removeFromIndex(pending.pasteId)) pending.delete();
        });
        Repo.get(Paste.class).query()
                .where("indexedInElastic", false)
                .where("updatedAt", "<", java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)))
                .limit(200)
                .all()
                .forEach(ElasticPaste::store);
    }

    public static void updateEngagement(Paste paste) {
        if (Pastefy.getInstance().isElasticsearchEnabled()) {
            try {
                Pastefy.getInstance()
                        .getElasticsearchClient()
                        .updateByQuery(u -> u
                            .index("pastefy_pastes")
                                .query(q -> q.term(t -> t.field("id").value(String.valueOf(paste.getId()))))
                                .script(s -> s
                                        .source(su -> su.scriptString("ctx._source.engagementScore = params.engagementScore"))
                                        .params("engagementScore", JsonData.of(paste.getEngagementScore()))
                                )
                        );
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    public static void updateTags(Paste paste) {
        if (Pastefy.getInstance().isElasticsearchEnabled()) {
            try {
                Pastefy.getInstance()
                        .getElasticsearchClient()
                        .updateByQuery(u -> u
                            .index("pastefy_pastes")
                                .query(q -> q.term(t -> t.field("id").value(String.valueOf(paste.getId()))))
                                .script(s -> s
                                    .source(su -> su.scriptString("ctx._source.tags = params.tags"))
                                    .params("engagementScore", JsonData.of(paste.getTags()))
                                )
                        );
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
    public static void updatePasteUser(Paste paste) {
        if (Pastefy.getInstance().isElasticsearchEnabled()) {
            try {
                Pastefy.getInstance()
                        .getElasticsearchClient()
                        .updateByQuery(u -> u
                            .index("pastefy_pastes")
                                .query(q -> q.term(t -> t.field("id").value(String.valueOf(paste.getId()))))
                                .script(s -> s
                                    .source(su -> su.scriptString("ctx._source.engagementScore = params.engagementScore"))
                                    .params("engagementScore", JsonData.of(paste.getEngagementScore()))
                                )
                        );
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
}

package de.interaapps.pastefy.model.responses.paste;

import com.google.gson.annotations.SerializedName;
import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.model.database.Paste;
import de.interaapps.pastefy.model.database.PasteAIInfo;
import de.interaapps.pastefy.model.database.User;
import de.interaapps.pastefy.model.elastic.ElasticPaste;
import de.interaapps.pastefy.model.responses.user.PublicUserResponse;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.orm.Repo;

import java.util.List;

public class PasteResponse {
    public boolean exists = false;
    public String id;
    public String content;
    public String title;
    public boolean encrypted = false;
    public String folder;
    public String userId;
    public Paste.Visibility visibility;
    public String forkedFrom;

    @SerializedName("raw_url")
    public String rawURL;
    public Paste.Type type;
    /** ISO-8601 instant in UTC, for example 2026-12-29T02:13:00Z. */
    public String createdAt = null;
    public String expireAt = null;
    public List<String> tags;

    public PublicUserResponse user;

    public Boolean starred = null;

    public PasteAiInfoResponse aiInfo;

    /** Set for pastes of type FILE. */
    public FileInfo file;

    public static class FileInfo {
        public String name;
        public long size;
        public String contentType;
        /** True for raster images (PNG, JPEG, GIF, WebP, checked by content) that the paste page may preview. */
        public boolean previewable;
        public String sha256;
        @SerializedName("download_url")
        public String downloadURL;
    }

    /**
     * The key of the paste this one was forked from, when the viewer may know it: a fork of an Unlisted or
     * Private paste would otherwise hand anyone the original's link. Its owner and admins still see it.
     */
    private static String visibleOriginal(String originalKey, User viewer) {
        if (originalKey == null) return null;
        Paste original = Repo.get(Paste.class).where("key", originalKey).first();
        if (original == null) return null;
        if (original.isPublic()) return originalKey;
        if (viewer != null && (viewer.isAdmin() || java.util.Objects.equals(viewer.getId(), original.getUserId())))
            return originalKey;
        return null;
    }

    public PasteResponse(ElasticPaste paste) {
        if (paste == null) {
            return;
        }
        id = paste.key;
        rawURL = Pastefy.getInstance().getConfig().get("server.name", "http://localhost") + "/" + id + "/raw";
        title = paste.title;
        content = paste.content;
        createdAt = de.interaapps.pastefy.helper.time.TimeFormat.iso(paste.createdAt);
        expireAt = de.interaapps.pastefy.helper.time.TimeFormat.iso(paste.expireAt);

        encrypted = paste.encrypted;
        userId = paste.userId;
        forkedFrom = visibleOriginal(paste.forkedFrom, null);
        visibility = paste.visibility;
        if (paste.folder != null)
            folder = paste.folder;
        type = paste.type;
        exists = true;

        //tags = List.of(paste.tags);
        if (paste.user != null) {
            user = new PublicUserResponse(paste.user);
        }
    }
    public PasteResponse(Paste paste, User currentUser, boolean fetchStar, boolean fetchUser) {
        if (paste == null) {
            return;
        }
        id = paste.getKey();
        rawURL = Pastefy.getInstance().getConfig().get("server.name", "http://localhost") + "/" + id + "/raw";
        title = paste.getTitle();
        content = paste.getContent();
        createdAt = de.interaapps.pastefy.helper.time.TimeFormat.iso(paste.createdAt);
        expireAt = de.interaapps.pastefy.helper.time.TimeFormat.iso(paste.expireAt);

        encrypted = paste.isEncrypted();
        userId = paste.getUserId();
        forkedFrom = visibleOriginal(paste.getForkedFrom(), currentUser);
        visibility = paste.getVisibility();
        if (paste.getFolderId() != null)
            folder = paste.getFolderId();
        type = paste.getType();
        exists = true;

        tags = paste.getTags();

        if (paste.isFile()) {
            de.interaapps.pastefy.model.database.PasteFile pasteFile = paste.getFile();
            if (pasteFile != null) {
                file = new FileInfo();
                file.name = pasteFile.fileName;
                file.size = pasteFile.size == null ? 0 : pasteFile.size;
                file.contentType = pasteFile.detectedType != null ? pasteFile.detectedType : pasteFile.contentType;
                file.previewable = pasteFile.detectedType != null;
                file.sha256 = pasteFile.sha256;
                file.downloadURL = Pastefy.getInstance().getConfig().get("server.name", "http://localhost") + "/api/v2/paste/" + id + "/file";
            }
        }

        if (fetchUser && paste.getUserId() != null) {
            User pasteUser = paste.getUser();
            if (pasteUser != null) {
                user = new PublicUserResponse(pasteUser);
            }
        }

        if (currentUser != null && fetchStar) {
            starred = currentUser.hasStarred(paste);
        }
    }

    public PasteResponse shortenContent() {
        if (content != null && content.length() > 303)
            content = content.substring(0, 300) + "...";
        return this;
    }

    public static PasteResponse create(Paste paste, Exchange exchange, User currentUser, boolean fetchStar, boolean fetchUser) {
        PasteResponse pasteResponse = new PasteResponse(paste, currentUser, fetchStar, fetchUser);
        if (exchange != null) {
            if ("true".equalsIgnoreCase(exchange.query("shorten_content", "false"))) {
                pasteResponse.shortenContent();
            }
            if ("true".equalsIgnoreCase(exchange.query("with_ai_analysis", "false"))) {
                PasteAIInfo aiInfo = paste.getAiInfo();
                System.out.println(aiInfo);
                if (aiInfo != null) {
                    pasteResponse.aiInfo = new PasteAiInfoResponse(paste.getAiInfo());
                }
            }
        }
        return pasteResponse;
    }
    public static PasteResponse create(Paste paste, Exchange exchange, User currentUser, boolean fetchStar) {
        return create(paste, exchange, currentUser, fetchStar, true);
    }
    public static PasteResponse create(Paste paste, Exchange exchange, User currentUser) {
        return create(paste, exchange, currentUser, true);
    }
}

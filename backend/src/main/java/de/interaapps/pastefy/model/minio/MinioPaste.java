package de.interaapps.pastefy.model.minio;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.model.database.Paste;
import io.minio.*;
import io.minio.errors.*;
import org.javawebstack.abstractdata.AbstractElement;
import org.javawebstack.abstractdata.AbstractObject;
import org.javawebstack.orm.Repo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

public class MinioPaste extends AbstractObject {
    public MinioPaste setObjectName(String objectName) {
        set("objectName", objectName);
        return this;
    }
    public MinioPaste setBucket(String bucket) {
        set("bucket", bucket);
        return this;
    }
    public MinioPaste setServer(String server) {
        set("server", server);
        return this;
    }
    public MinioPaste setRegion(String region) {
        set("region", region);
        return this;
    }
    public MinioPaste setETAG(String etag) {
        set("etag", etag);
        return this;
    }

    public String getObjectName() {
        return get("objectName").string();
    }

    public String getBucket() {
        return get("bucket", AbstractElement.fromObject(Pastefy.getInstance().getConfig().get("minio.bucket", "pastefy"))).string();
    }

    public String getServer() {
        return get("bucket", AbstractElement.fromObject(Pastefy.getInstance().getConfig().get("server.bucket"))).string();
    }

    public String getRegion() {
        return get("region").string();
    }

    public String getETAG() {
        return get("etag").string();
    }


    /**
     * Copies the paste's text to S3 and points the paste at it, unless a newer save came first. Each version gets its
     * own object, so a slow upload of an older version can't overwrite the object a newer save points to, and the
     * paste row only switches to the copy while it's still the version that was uploaded.
     */
    public static void store(Paste paste) {
        if (!Pastefy.getInstance().isMinioEnabled()) return;
        Integer version = paste.getVersion();
        Paste before = Repo.get(Paste.class).where("id", paste.getId()).first();
        if (before == null || !java.util.Objects.equals(before.getVersion(), version)) return; // a newer save stores itself
        MinioPaste previous = MinioPaste.fromPaste(before);
        if (previous == null && paste.getReplacedStorageReference() != null) {
            // The row already holds the new text; the copy it replaced is remembered on the paste
            try {
                previous = fromObject(AbstractElement.fromJson(paste.getReplacedStorageReference()).object());
            } catch (RuntimeException ignored) {
            }
        }

        paste.setCachedContents(paste.getContent(false));
        byte[] bytes = paste.getCachedContents().getBytes(StandardCharsets.UTF_8);
        String objectName = generateObjectName(paste, version);
        try {
            ObjectWriteResponse objectWriteResponse = Pastefy.getInstance().getMinioClient().putObject(
                    PutObjectArgs.builder()
                        .bucket(Pastefy.getInstance().getMinioBucket())
                        .object(objectName)
                        .contentType("text/plain")
                        .tags(new HashMap() {{
                            put("userId", paste.getUserId() != null ? paste.getUserId() : "anonymous");
                            put("paste", paste.getKey());
                        }})
                        .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                        .build()
            );

            String jsonString = new MinioPaste()
                    .setServer(Pastefy.getInstance().getConfig().get("minio.server"))
                    .setBucket(objectWriteResponse.bucket())
                    .setObjectName(objectWriteResponse.object())
                    .setRegion(objectWriteResponse.region() == null ? Pastefy.getInstance().getConfig().get("minio.region") : objectWriteResponse.region())
                    .setETAG(objectWriteResponse.etag())
                    .toJsonString();

            Map<String, Object> update = new HashMap<>();
            update.put("content", jsonString);
            update.put("storage_type", Paste.StorageType.S3);

            var query = Repo.get(Paste.class).where("id", paste.getId());
            if (version != null) query = query.where("version", version);
            query.update(update);

            Paste after = Repo.get(Paste.class).where("id", paste.getId()).first();
            MinioPaste current = after == null ? null : MinioPaste.fromPaste(after);
            if (current != null && objectName.equals(current.getObjectName())) {
                paste.setStorageReference(jsonString, Paste.StorageType.S3);
                // The copy this one replaces is no longer used
                if (previous != null && !objectName.equals(previous.getObjectName()))
                    removeQuietly(previous);
            } else {
                // A newer save won while this one uploaded; its copy stays and this one isn't used
                removeQuietly(new MinioPaste().setBucket(objectWriteResponse.bucket()).setObjectName(objectName)
                        .setRegion(objectWriteResponse.region()));
            }
        } catch (ErrorResponseException | InsufficientDataException | InternalException | InvalidKeyException |
                 InvalidResponseException | IOException | NoSuchAlgorithmException | ServerException |
                 XmlParserException e) {
            throw new RuntimeException(e);
        }
    }

    private static void removeQuietly(MinioPaste object) {
        try {
            var args = RemoveObjectArgs.builder().bucket(object.getBucket()).object(object.getObjectName());
            if (object.has("region") && !object.get("region").isNull()) args.region(object.getRegion());
            Pastefy.getInstance().getMinioClient().removeObject(args.build());
        } catch (Exception e) {
            System.err.println("S3: couldn't remove unused copy " + object.getObjectName() + ": " + e.getMessage());
        }
    }

    public static MinioPaste fromObject(AbstractObject object) {
        MinioPaste minioPaste = new MinioPaste();
        object.forEach(minioPaste::set);
        return minioPaste;
    }
    public static MinioPaste fromPaste(Paste paste) {
        if (paste.getStorageType() != Paste.StorageType.S3) return null;
        return fromObject(AbstractElement.fromJson(paste.getRawContent()).object());
    }

    public static void delete(Paste paste) {
        if (Pastefy.getInstance().isMinioEnabled()) {
            try {
                MinioPaste minioPaste = fromPaste(paste);

                Pastefy.getInstance().getMinioClient().removeObject(RemoveObjectArgs.builder()
                    .bucket(minioPaste.getBucket())
                    .region(minioPaste.getRegion())
                    .object(minioPaste.getObjectName())
                        .build());
            } catch (ErrorResponseException | InsufficientDataException | InternalException | InvalidKeyException |
                     InvalidResponseException | IOException | NoSuchAlgorithmException | ServerException |
                     XmlParserException e) {
                throw new RuntimeException(e);
            }
        }
    }

    public static GetObjectResponse get(Paste paste) {
        try {
            MinioPaste minioPaste = fromPaste(paste);
            return Pastefy.getInstance().getMinioClient().getObject(
                    GetObjectArgs.builder()
                        .bucket(minioPaste.getBucket())
                        .region(minioPaste.getRegion())
                        .object(minioPaste.getObjectName())
                        .build()
            );
        } catch (ErrorResponseException | InsufficientDataException | InternalException | InvalidKeyException |
                 InvalidResponseException | IOException | NoSuchAlgorithmException | ServerException |
                 XmlParserException e) {
            throw new RuntimeException(e);
        }
    }

    public static String generateObjectName(Paste paste, Integer version) {
        String name = generateObjectName(paste);
        return version == null ? name : name.replace("/contents.txt", "/contents-v" + version + ".txt");
    }

    public static String generateObjectName(Paste paste) {
        String key = paste.getKey();

        String prefix = "";
        if (key != null && key.length() >= 4) {
            prefix = key.substring(0, 2) + "/" + key.substring(2, 4) + "/";
        }

        if (paste.getUserId() != null) {
            return "pastes/" + paste.getUserId() + "/" + prefix + key + "/contents.txt";
        }

        return "pastes/anonymous/" + prefix + key + "/contents.txt";
    }
}

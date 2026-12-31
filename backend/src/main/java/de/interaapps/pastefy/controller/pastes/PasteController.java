package de.interaapps.pastefy.controller.pastes;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.exceptions.AuthenticationException;
import de.interaapps.pastefy.controller.HttpController;
import de.interaapps.pastefy.exceptions.NotFoundException;
import de.interaapps.pastefy.exceptions.PastePrivateException;
import de.interaapps.pastefy.exceptions.PermissionsDeniedException;
import de.interaapps.pastefy.helper.RequestHelper;
import de.interaapps.pastefy.model.database.*;
import de.interaapps.pastefy.model.database.algorithm.PublicPasteEngagement;
import de.interaapps.pastefy.model.database.algorithm.TagListing;
import de.interaapps.pastefy.model.queryparams.PasteQueryParameters;
import de.interaapps.pastefy.model.requests.paste.AddFriendToPasteRequest;
import de.interaapps.pastefy.model.requests.paste.CreatePasteRequest;
import de.interaapps.pastefy.model.requests.paste.EditPasteRequest;
import de.interaapps.pastefy.model.requests.paste.SetTagsRequest;
import de.interaapps.pastefy.model.elastic.ElasticPaste;
import de.interaapps.pastefy.model.responses.paste.TagsResponse;
import de.interaapps.pastefy.model.responses.ActionResponse;
import de.interaapps.pastefy.model.responses.paste.CreatePasteResponse;
import de.interaapps.pastefy.model.responses.paste.PasteResponse;
import de.interaapps.pastefy.services.PasteService;
import org.javawebstack.abstractdata.AbstractElement;
import org.javawebstack.abstractdata.AbstractObject;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.router.annotation.PathPrefix;
import org.javawebstack.http.router.router.annotation.With;
import org.javawebstack.http.router.router.annotation.params.Attrib;
import org.javawebstack.http.router.router.annotation.params.Body;
import org.javawebstack.http.router.router.annotation.params.Path;
import org.javawebstack.http.router.router.annotation.verbs.Delete;
import org.javawebstack.http.router.router.annotation.verbs.Get;
import org.javawebstack.http.router.router.annotation.verbs.Post;
import org.javawebstack.http.router.router.annotation.verbs.Put;
import org.javawebstack.orm.Repo;
import org.javawebstack.orm.query.Query;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@PathPrefix("/api/v2/paste")
public class PasteController extends HttpController {

    @Post
    @With({"rate-limiter", "auth-login-required-create", "awaiting-access-check", "blocked-check"})
    public CreatePasteResponse create(Exchange exchange, @Body CreatePasteRequest request, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        if (authKey != null)
            authKey.checkPermission("pastes:create", "pastes:write");


        if (request.type == Paste.Type.FILE)
            throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Upload files with POST /api/v2/paste/file");

        CreatePasteResponse response = new CreatePasteResponse();

        Paste paste = new Paste();

        Folder folder = Repo.get(Folder.class).where("key", request.folder).first();

        if (user != null) {
            paste.setUserId(user.getId());

            if (folder != null && folder.getUserId().equals(user.getId()))
                paste.setFolder(folder);
        }

        Pastefy.getInstance().checkPasteSize(request.content);
        paste.setTitle(request.title);
        paste.setContent(request.content);
        paste.setEncrypted(request.encrypted);
        paste.setType(request.type);

        // Only the owner can open a private paste, so a paste with no owner can't be private
        if (user == null && request.visibility == Paste.Visibility.PRIVATE)
            throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Sign in to make a private paste, or choose Unlisted to share it by link");
        paste.setVisibility(request.visibility);

        if (request.forkedFrom != null) {
            Paste forkedFrom = Repo.get(Paste.class).where("key", request.forkedFrom).first();
            if (forkedFrom != null) {
                paste.setForkedFrom(request.forkedFrom);
                if (forkedFrom.isPublic()) {
                    Pastefy.getInstance().executeAsync(() -> PublicPasteEngagement.addInterestFromPaste(forkedFrom, 10));
                }
            }
        }


        if (request.expireAt != null && request.expireAt.length() >= 16) {
            paste.setExpireAt(request.expireAt);
        }

        paste.save();


        if (request.tags != null) {
            for (String tag : request.tags) {
                paste.addTag(tag);
            }
        }

        response.success = true;
        response.paste = PasteResponse.create(paste, exchange, user);


        if (request.ai && !request.encrypted && Pastefy.getInstance().aiEnabled()) {
            Pastefy.getInstance().executeAsync(() -> {
                try {
                    AtomicInteger count = new AtomicInteger();
                    AbstractObject aiResponse = Pastefy.getInstance().getPasteAI().generateTags(paste);
                    aiResponse.array("tags")
                            .stream()
                            .map(AbstractElement::string)
                            .filter(t -> request.tags == null || !request.tags.contains(t))
                            .filter(t -> count.incrementAndGet() < 6)
                            .forEach(paste::addTag);

                    if (paste.getType() != Paste.Type.PASTE) return;

                    if ("".equals(paste.getTitle()) && !aiResponse.string("file_name", "").isEmpty()) {
                        paste.setTitle(aiResponse.string("file_name"));
                        paste.save();
                    }
                    if (!paste.getTitle().contains(".") && !aiResponse.string("file_extension", "").isEmpty()) {
                        paste.setTitle(paste.getTitle() + "." + aiResponse.string("file_extension"));
                        paste.save();
                    }
                } catch (Exception ignored) {}
            });
        }

        return response;
    }

    @Get
    @With({"auth-login-required-read"})
    public List<PasteResponse> getPastes(Exchange exchange, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        if (authKey != null)
            authKey.checkPermission("pastes:read");

        return PasteService.getAllPastes(exchange, PasteQueryParameters.from(exchange));
    }

    @Put("/{id}")
    @With({"auth", "awaiting-access-check", "blocked-check"})
    public ActionResponse putPaste(@Body EditPasteRequest request, @Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        if (authKey != null)
            authKey.checkPermission("pastes:edit", "pastes:write");

        ActionResponse response = new ActionResponse();
        Paste paste = Repo.get(Paste.class).where("key", id).first();

        if (paste == null) {
            throw new NotFoundException();
        }

        if ((paste.getUserId() != null && paste.getUserId().equals(user.getId())) || user.type == User.Type.ADMIN) {
            // A file paste keeps its file; only its details (title, tags, visibility, expiry, folder) can change
            if (paste.isFile() && (request.content != null || (request.type != null && request.type != Paste.Type.FILE) || Boolean.TRUE.equals(request.encrypted)))
                throw new de.interaapps.pastefy.exceptions.HTTPException(400, "A file paste's file can't be edited. Upload a new file instead.");
            if (!paste.isFile() && request.type == Paste.Type.FILE)
                throw new de.interaapps.pastefy.exceptions.HTTPException(400, "A text paste can't be turned into a file paste");

            if (request.title != null)
                paste.setTitle(request.title);
            if (request.content != null) {
                Pastefy.getInstance().checkPasteSize(request.content);
                paste.setContent(request.content);
            }
            if (request.folder != null && !request.folder.equals(paste.getFolderId())) {
                if (request.folder.isEmpty()) {
                    // "" takes the paste out of its folder
                    paste.setFolder((String) null);
                } else {
                    Folder target = Repo.get(Folder.class).where("key", request.folder).first();
                    if (target == null)
                        throw new de.interaapps.pastefy.exceptions.HTTPException(400, "That folder doesn't exist");
                    // Admins can file any paste in any folder; everyone else only in their own folders. The paste keeps its owner.
                    if (user.type != User.Type.ADMIN && !user.getId().equals(target.getUserId()))
                        throw new de.interaapps.pastefy.exceptions.HTTPException(403, "You can only put a paste in one of your own folders");
                    paste.setFolder(target);
                }
            }
            if (request.type != null)
                paste.setType(request.type);
            if (request.encrypted != null)
                paste.setEncrypted(request.encrypted);
            if (request.visibility != null) {
                // Only the owner can open a private paste, so a paste with no owner can't become private
                if (request.visibility == Paste.Visibility.PRIVATE && paste.getUserId() == null)
                    throw new de.interaapps.pastefy.exceptions.HTTPException(400, "A paste with no owner can't be private, because nobody could open it");
                paste.setVisibility(request.visibility);
            }

            if (request.expireAt != null && request.expireAt.isBlank()) {
                // "" removes the expiry
                paste.clearExpireAt();
            } else if (request.expireAt != null && request.expireAt.length() >= 16) {
                paste.setExpireAt(request.expireAt);
            }

            if (request.tags != null) {
                List<String> tags = paste.getTags();
                request.tags.stream().filter(t -> !tags.contains(t)).forEach(tag -> {
                    PasteTag pTag = new PasteTag();
                    pTag.paste = paste.getKey();
                    pTag.tag = tag;
                    pTag.save();
                    TagListing.updateCount(pTag.tag);
                });
                tags.stream().filter(t -> !request.tags.contains(t)).forEach(t -> {
                    Repo.get(PasteTag.class).where("paste", paste.getKey()).where("tag", t).delete();
                    TagListing.updateCount(t);
                });
            }

            paste.save();
            response.success = true;
        } else {
            throw new PermissionsDeniedException();
        }
        return response;
    }

    @Get("/{id}")
    @With({"auth-login-required-read", "awaiting-access-check", "blocked-check"})
    public PasteResponse getPaste(Exchange exchange, @Path("id") String id, @Attrib("user") User signedIn, @Attrib("authkey") AuthKey authKey) {
        User user = AuthKey.pasteReader(signedIn, authKey);
        Paste paste = Repo.get(Paste.class).where("key", id).first();

        if (paste == null) {
            throw new NotFoundException();
        }

        if (paste.isPrivate() && (user == null || !Objects.equals(user.id, paste.getUserId()))) {
            throw new PastePrivateException();
        }

        if (paste.isPublic()) {
            if (user == null || !Objects.equals(user.id, paste.getUserId())) {
                Pastefy.getInstance().executeAsync(() ->
                        PublicPasteEngagement.addInterestFromPaste(paste, "true".equalsIgnoreCase(exchange.query("from_frontend", "false")) ? (user == null ? 5 : 4) : 2));
            }
        }

        if (Pastefy.getInstance().analyticsEnabled() && "true".equalsIgnoreCase(exchange.query("from_frontend", "false"))) {
            Pastefy.getInstance().getAnalyticsService().track(exchange, paste, user, de.interaapps.pastefy.analytics.AnalyticsService.VisitType.PAGE);
        }

        return PasteResponse.create(paste, exchange, user);
    }

    @Delete("/{id}")
    @With({"auth", "awaiting-access-check", "blocked-check"})
    public ActionResponse deletePaste(Exchange exchange, @Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        if (authKey != null)
            authKey.checkPermission("pastes:delete");

        ActionResponse response = new ActionResponse();
        Paste paste = Repo.get(Paste.class).where("key", id).first();

        if (paste == null) {
            throw new NotFoundException();
        }

        if ((paste.getUserId() != null && paste.getUserId().equals(user.getId())) || user.type == User.Type.ADMIN) {
            paste.delete();
            response.success = true;
        } else {
            throw new PermissionsDeniedException();
        }

        return response;
    }

    /**
     * Replace a paste's tags. Any signed-in user may do this on a public paste; on other pastes only the owner
     * (or an admin) may.
     */
    @Put("/{id}/tags")
    @With({"auth-login-required-read", "awaiting-access-check", "blocked-check"})
    public TagsResponse setTags(@Body SetTagsRequest request, @Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        // Signed-out visitors may edit tags on public pastes only when PASTEFY_ANONYMOUS_TAG_EDITING is on
        if (user == null && !Pastefy.getInstance().isAnonymousTagEditingEnabled())
            throw new AuthenticationException();
        if (authKey != null)
            authKey.checkPermission("pastes:edit", "pastes:write");

        Paste paste = Repo.get(Paste.class).where("key", id).first();
        if (paste == null)
            throw new NotFoundException();

        boolean owner = user != null && paste.getUserId() != null && paste.getUserId().equals(user.getId());
        boolean admin = user != null && user.type == User.Type.ADMIN;
        if (!paste.isPublic() && !owner && !admin) {
            if (paste.isPrivate()) throw new NotFoundException();
            throw new PermissionsDeniedException();
        }

        Set<String> wanted = new LinkedHashSet<>();
        if (request.tags != null) {
            for (String raw : request.tags) {
                if (raw == null) continue;
                String tag = raw.replaceAll("\\p{Cntrl}", "").trim();
                if (tag.isEmpty()) continue;
                if (tag.length() > 30) tag = tag.substring(0, 30).trim();
                wanted.add(tag);
                if (wanted.size() >= 20) break;
            }
        }

        List<String> current = paste.getTags();
        for (String tag : wanted) {
            if (!current.contains(tag)) {
                PasteTag pTag = new PasteTag();
                pTag.paste = paste.getKey();
                pTag.tag = tag;
                pTag.save();
                TagListing.updateCount(tag);
            }
        }
        for (String tag : current) {
            if (!wanted.contains(tag)) {
                Repo.get(PasteTag.class).where("paste", paste.getKey()).where("tag", tag).delete();
                TagListing.updateCount(tag);
            }
        }
        Pastefy.getInstance().executeAsync(() -> ElasticPaste.updateTags(paste));

        TagsResponse response = new TagsResponse();
        response.success = true;
        response.tags = paste.getTags();
        return response;
    }

    @Post("/{id}/star")
    @With({"auth-login-required-read", "awaiting-access-check", "blocked-check", "auth"})
    public ActionResponse starPaste(@Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        authKey.checkPermission("stars:create");
        Paste paste = Paste.getAccessiblePasteOrFail(id, user);
        user.star(paste);
        return new ActionResponse(true);
    }

    @Delete("/{id}/star")
    @With({"auth-login-required-read", "awaiting-access-check", "blocked-check", "auth"})
    public ActionResponse unstarPaste(@Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        authKey.checkPermission("stars:delete");
        Paste paste = Paste.getAccessiblePasteOrFail(id, user);
        user.unstar(paste);
        return new ActionResponse(true);
    }

    @Post("/{id}/friend")
    @Deprecated
    @With({"auth", "awaiting-access-check", "blocked-check"})
    public ActionResponse addFriend(Exchange exchange, @Body AddFriendToPasteRequest request, @Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey requestAuthKey) {
        throw new RuntimeException("NOT IMPLEMENTED");
    }

    @Post("/{id}/ai-analysis")
    @With({"admin"})
    public ActionResponse createAiAnalysisJob(@Path("id") String id, @Attrib("user") User user, @Attrib("authkey") AuthKey requestAuthKey) {
        requestAuthKey.checkPermission("pastes.ai_analysis:create");
        if (!Pastefy.getInstance().aiEnabled()) {
            throw new RuntimeException("AI features are disabled");
        }
        Pastefy.getInstance().getPasteAIInfoService().enqueue(Paste.getAccessiblePasteOrFail(id, user));
        return new ActionResponse(true);
    }
}

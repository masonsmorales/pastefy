package de.interaapps.pastefy.model.database;

import de.interaapps.pastefy.exceptions.PermissionsDeniedException;
import org.javawebstack.abstractdata.AbstractArray;
import org.javawebstack.orm.Model;
import org.javawebstack.orm.annotation.Column;
import org.javawebstack.orm.annotation.Dates;
import org.javawebstack.orm.annotation.Table;
import org.javawebstack.webutils.util.RandomUtil;

import java.sql.Timestamp;

@Dates
@Table("auth_keys")
public class AuthKey extends Model {
    @Column
    public int id;

    @Column(size = 60)
    private String key;

    @Column(size = 255)
    public String accessToken;

    @Column(size = 255)
    public String refreshToken;

    @Column(size = 8)
    public String userId;

    @Column
    public Type type = Type.USER;

    @Column
    private AbstractArray scopes;

    /** Browser sessions only: true when "Remember me" was ticked at sign-in. */
    @Column
    public Boolean remember;

    /** Browser sessions only: the session ends at this time even if it is in use. */
    @Column
    public Timestamp expiresAt;

    /** Browser sessions only: last request made with this key, updated at most once a minute. */
    @Column
    public Timestamp lastUsedAt;

    @Column
    public Timestamp createdAt;

    @Column
    public Timestamp updatedAt;

    public AuthKey() {
        key = RandomUtil.string(60);
    }

    public String getKey() {
        return key;
    }

    /**
     * The user a paste read counts as: a key without pastes:read reads like a signed-out visitor, so it can't
     * open its owner's private pastes.
     */
    public static User pasteReader(User user, AuthKey key) {
        return key != null && !key.hasPermission("pastes:read") ? null : user;
    }

    public boolean hasPermission(String permission) {
        if (permission.equals(""))
            return true;

        return hasScope(permission) || hasScope(permission.split(":")[0]);
    }

    /**
     * Standard: group.permission:action
     * or pastefy|paste:read (Will passthrough the request but adds a user-id header)
     */
    public void checkPermission(String... permissions) {
        for (String permission : permissions) {
            if (hasPermission(permission))
                return;
        }
        throw new PermissionsDeniedException();
    }

    public AuthKey addScope(String scope) {
        if (scopes == null)
            scopes = new AbstractArray();
        scopes.add(scope);
        return this;
    }

    private boolean hasScope(String scope) {
        if (type != Type.ACCESS_TOKEN)
            return true;

        if (scopes == null)
            return false;
        return scopes.stream().anyMatch(scope1 -> scope1.string().equals(scope));
    }

    public enum Type {
        API, USER, ACCESS_TOKEN
    }
}

package de.interaapps.pastefy.model.responses.user;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.model.database.User;

import java.util.ArrayList;
import java.util.List;

public class UserResponse {

    public boolean loggedIn = false;
    public String id;
    public String name;
    public String displayName;
    public String color;
    public String profilePicture;
    public String authType;
    public List<String> authTypes = new ArrayList<>(Pastefy.getInstance().getOAuth2Strategy().getProviders().keySet());
    public boolean localAuthEnabled = Pastefy.getInstance().isLocalAuthEnabled();
    public boolean registrationEnabled = Pastefy.getInstance().isLocalRegistrationEnabled();
    public boolean passwordResetEnabled = Pastefy.getInstance().isPasswordResetEnabled();
    /** Own email address, shown in account settings (local accounts only). */
    public String email;
    public User.Type type;
    /** Time zone picked in account settings, or null to follow the browser. */
    public String timeZone;

    public UserResponse(User user) {
        if (user == null)
            return;

        name = user.getUniqueName();
        displayName = user.getName();
        authType = user.getAuthProvider().getName();
        // color = user.getFavouriteColor();
        color = "#f52966";
        profilePicture = user.getAvatar();
        id = user.getId();
        loggedIn = true;

        type = user.type == null ? User.Type.USER : user.type;
        timeZone = user.timeZone;
        if (user.authProvider == User.AuthenticationProvider.LOCAL)
            email = user.eMail;
    }
}

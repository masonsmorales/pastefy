<p align="center">
    <a>
    <picture>
        <source media="(prefers-color-scheme: dark)" srcset="/.github/logo-white.svg">
        <source media="(prefers-color-scheme: light)" srcset="/.github/logo-black.svg" />
        <img src="/.github/logo-black.svg" width="200px" />
    </picture>
    </a>
</p>


<img src="./.github/screenshots/paste.png" width="100%" >

Pastefy is an open source alternative to Gists or Pastebin.<br>
You want to share some code to your friends or just save it for yourself? Just paste it.

Try out the public instance https://pastefy.app <br>
Visit the docs for everything around Pastefy here: https://docs.pastefy.app

## Features
- Raw-Preview
- Copy Button
- Fork
- An API ([Docs](https://docs.pastefy.app/api/))
  - [Javascript/Typescript](https://github.com/interaapps/js-api-clients?tab=readme-ov-file#pastefy)
  - [Java](https://github.com/interaapps/pastefy-java-apiclient)
  - [Go](https://github.com/interaapps/pastefy-go-api)
- Log in
  - Folders 
  - See your created pastes
  - delete created pastes
- Create paste with `curl -F f=@file.txt pastefy.app`
- Extensions:
  - VS-Code
  - Raycast
- Previews for (file extension)
  - **[See examples here](https://pastefy.app/EByZpNoS)**
  - Markdown (.md)
  - Mermaid (.mermaid or .mmd)
  - SVG (.svg)
  - CSV (.csv)
  - GeoJSON (.geojson)
  - Diff (.diff)
  - calendar (.ics)
  - regex (.regex)
  - [Asciinema recordings](https://docs.pastefy.app/features/integrations/asciinema.html) (.cast) [(Example)](https://pastefy.app/ar9ehz8w)

## About this fork

This fork of [interaapps/pastefy](https://github.com/interaapps/pastefy) adds:

1. **New pastes default to Public** (web form, JSON API and `curl -F` uploads). You can still pick Unlisted or Private. Encrypted pastes switch to Unlisted automatically, because Pastefy never lists encrypted pastes publicly.
2. **Google sign-in over OpenID Connect (OIDC)**, which works with personal Google accounts.
3. **Microsoft sign-in over OIDC**, which works with personal Microsoft accounts.
4. **Local username/password sign-in** with a default `admin` account that must change its password at first login.
5. **Admin delete everywhere**: admins see a trash icon on every paste card (Explore, tags, search, profiles, folders, stars, the admin list) and on the paste page, including anonymous public pastes. The server checks the admin role on every delete.
6. **Expiry prefill**: turning on "Expires" fills in 24 hours from now instead of leaving the date blank.

### How sign-in is secured

- Google and Microsoft use the authorization code flow with **PKCE** (S256), a single-use **state** value tied to your browser by an HttpOnly, SameSite=Lax cookie (Secure when `SERVER_NAME` is https), and a **nonce**.
- The ID token's signature is checked against the provider's published keys (RS256 only), along with issuer, audience, expiry and nonce. Accounts are matched on the provider's stable subject ID, never on email address.
- Google and Microsoft access and refresh tokens are not stored. Pastefy keeps only its own session key.
- Local passwords are hashed with **Argon2id** (m=19 MiB, t=2, p=1). New passwords need at least 12 characters and can't contain the username.
- After 10 failed logins for a username, or 20 from one IP address, local login is refused for 15 minutes.
- Until the admin changes the initial password, that session works only for the change-password call; every other request is treated as signed out.
- Changing the password signs out the account's other browser sessions. API keys keep working.
- Client IDs, secrets and the initial admin password come only from environment variables or `.env`. The repository contains no secrets.

> `SERVER_NAME` must be the exact public origin of your instance, for example `https://paste.example.com` (scheme, host and port if not default, and no trailing slash). The redirect URIs below are built from it, and they must match the provider registration character for character.

### Google sign-in

1. Open the [Google Cloud Console](https://console.cloud.google.com/), then create or select a project.
2. Go to **Google Auth Platform → Branding**. Set an app name and a support email.
3. Under **Audience**, choose **External**. While the app is in *Testing*, add the Google account(s) you will sign in with as **test users**. You can also publish the app. It asks only for `openid`, `email` and `profile`, which are non-sensitive scopes.
4. Under **Clients**, click **Create client**, choose **Web application**, and add this **Authorized redirect URI**:
   ```
   {SERVER_NAME}/api/v2/auth/oauth2/google/callback
   ```
   For example `https://paste.example.com/api/v2/auth/oauth2/google/callback`. Google requires https here, except for `http://localhost`.
5. Copy the client ID and client secret into your environment:
   ```properties
   OAUTH2_GOOGLE_CLIENT_ID=1234567890-abc.apps.googleusercontent.com
   OAUTH2_GOOGLE_CLIENT_SECRET=GOCSPX-...
   ```
The Google sign-in screen always lets you pick which signed-in Google account to use (`prompt=select_account`), which helps if your browser is signed in to several accounts.

### Microsoft sign-in

1. Open the [Microsoft Entra admin center](https://entra.microsoft.com/) (or the Azure portal), then go to **App registrations → New registration**. If you're asked for a directory, a free Azure account creates one.
2. Under **Supported account types**, choose **Personal Microsoft accounts only** (for outlook.com, hotmail.com and live.com accounts).
3. Under **Redirect URI**, choose platform **Web** and enter:
   ```
   {SERVER_NAME}/api/v2/auth/oauth2/microsoft/callback
   ```
4. Click **Register**. Copy the **Application (client) ID** from the Overview page.
5. Go to **Certificates & secrets → New client secret**. Copy the secret's **Value**, not its Secret ID. Note the expiry date and rotate the secret before it expires.
6. Set:
   ```properties
   OAUTH2_MICROSOFT_CLIENT_ID=00000000-0000-0000-0000-000000000000
   OAUTH2_MICROSOFT_CLIENT_SECRET=...
   OAUTH2_MICROSOFT_TENANT=consumers
   ```
   Keep `consumers` for a registration that allows personal accounts only. If you registered for "any Entra ID tenant and personal accounts", use `common`. For work or school accounts only, use `organizations` or your tenant ID.

No extra API permissions are needed. The `openid`, `email` and `profile` scopes are always allowed.

### Local login and the default admin

Local login is on by default (`PASTEFY_LOCAL_AUTH=true`). On the first start, Pastefy creates a local admin account named `admin` (change the name with `PASTEFY_LOCAL_ADMIN_USERNAME`).

- **If `PASTEFY_LOCAL_ADMIN_PASSWORD` is empty** (recommended), a random 20-character initial password is generated and printed **once** in the server log:
  ```bash
  docker compose logs pastefy | grep -A1 "created default admin"
  ```
- **If `PASTEFY_LOCAL_ADMIN_PASSWORD` is set**, that value is the initial password. Remove it from your configuration after the first login.

Either way, the first sign-in opens a dialog that can't be dismissed until you set a new password. The account is not recreated while it exists, so changing these variables later has no effect.

To turn off local login, set `PASTEFY_LOCAL_AUTH=false`. If you lose the admin password, you can delete the account row so it's recreated with a new initial password on the next start:
```sql
DELETE FROM pastefy_users WHERE auth_provider = 'LOCAL' AND auth_id = 'admin';
```
Pastes that the old admin account created stay in the database, but they're no longer linked to the new admin account.

To make a Google or Microsoft account an admin as well, sign in with it once, then promote it in **/admin → Users**, or set `type` to `ADMIN` for it in `pastefy_users`.

### Upgrading an existing Pastefy database

Start the fork with `PASTEFY_AUTOMIGRATE` left at its default (`true`). It adds the `password_hash` and `password_change_required` columns and the new `MICROSOFT` and `LOCAL` values to `pastefy_users.auth_provider`. Existing Google users keep their accounts, because Google's OIDC subject is the same ID the old Google login stored.

Pending Google and Microsoft logins are kept in memory for 10 minutes. If you run more than one instance behind a load balancer, use sticky sessions.


# Overview
- [Screenshots](#Screenshots)
- Deploy
  - [Docker](https://docs.pastefy.app/self-hosting/installation/docker.html)
  - [Docker-Compose](https://docs.pastefy.app/self-hosting/installation/docker-compose.html)
  - [Container-Less](#Container-Less)
- [Configuration](https://docs.pastefy.app/self-hosting/configuration.html)
- [Develop](#Develop)
- [API](https://docs.pastefy.app/api/)

# Screenshots
<img src="./.github/screenshots/home.png" width="46%" >
<img src="./.github/screenshots/paste.png" width="46%" >
<img src="./.github/screenshots/new.png" width="46%" >
<img src="./.github/screenshots/fullscreen.png" width="46%" >

## Deploy

See [Self-Hosting](https://docs.pastefy.app/self-hosting/index.html) for more options.

### Container-Less
```bash
git clone https://github.com/interaapps/pastefy.git
cd pastefy/frontend
npm run install
npm run build
cd ../backend
mvn clean package
cd ..
cp .env.example .env
nano .env
java -jar backend/target/backend.jar
```
Using intelliJ? Look at [Develop](#Develop)

## Configuration
See [Configuration](https://docs.pastefy.app/self-hosting/configuration.html) for all options.
### Adding login
You can choose between [INTERAAPPS](https://accounts.interaapps.de/developers) (best integration), [GOOGLE](#google-sign-in), [MICROSOFT](#microsoft-sign-in), [GITHUB](https://docs.github.com/en/developers/apps/building-oauth-apps/creating-an-oauth-app), [DISCORD](https://discord.com/developers/docs/topics/oauth2) or [TWITCH](https://dev.twitch.tv/docs/authentication) for the provider (You can use all of them at the same time).
```properties
OAUTH2_${provider}_CLIENT_ID=${client_id}
OAUTH2_${provider}_CLIENT_SECRET=${client_secret}
```
#### Example
```properties
OAUTH2_INTERAAPPS_CLIENT_ID=dan3q9n
OAUTH2_INTERAAPPS_CLIENT_SECRET=ASDFASDF
```


#### Custom OIDC Example
```properties
OAUTH2_CUSTOM_CLIENT_ID=CLIENT_ID
OAUTH2_CUSTOM_CLIENT_SECRET=SECRET
OAUTH2_CUSTOM_AUTH_ENDPOINT=https://accounts.interaapps.de/auth/oauth2
OAUTH2_CUSTOM_TOKEN_ENDPOINT=https://accounts.interaapps.de/api/v2/authorization/oauth2/access_token
OAUTH2_CUSTOM_USERINFO_ENDPOINT=https://accounts.interaapps.de/api/v2/oidc/userinfo
```

## Develop

#### Build frontend into the backend
```bash
# You might want to build the frontend
cd frontend
npm build prod
```

#### Frontend
Run the backend (On port 1337) and then go to the frontend and run
```bash
cd frontend
npm run serve
```

We are using IntelliJ Idea and Visual Studio code.

### API
You can find the docs of the Pastefy-Rest-APi here: [Docs](https://docs.pastefy.app/api/)


## Administration
If you want to give yourself the admin role, you have to log into your MySQL server and set `type` on your account to `ADMIN` in the `pastefy_users` table.

You'll find the admin panel under `https://YOUR_URL/admin`


## Extra Features

Read more here [Docs](https://docs.pastefy.app/features/index.html)

### Upload via Curl
```bash
curl -F f=@file.txt pastefy.app
```
### Asciinema support

configure: `nano ~/.config/asciinema/config`
```
[api]
url = https://pastefy.app
```

Using asciinema
```bash
asciinema rec test.cast
# ...
asciinema upload test.cast

# Authenticate via Pastefy
# Pastefy will request you to set the install-id via `echo YOUR_PASTEFY_API_KEY > ~/.config/asciinema/install-id`
asciinema auth

asciinema upload test.cast
```
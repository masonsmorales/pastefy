# Changelog

All notable changes to this fork are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Entries before 7.0.0 are from upstream [interaapps/pastefy](https://github.com/interaapps/pastefy), which does not keep a changelog.

## [Unreleased]

## [7.0.0] - 2026-12-29

### Changed
- **BREAKING:** New pastes are now `PUBLIC` by default instead of `UNLISTED`. This applies to the web editor, `POST /api/v2/paste` without a `visibility` field, and `curl -F` uploads. API clients that relied on the old default should send `"visibility": "UNLISTED"`. Encrypted pastes in the editor fall back to Unlisted, because Public is not offered for them.
- Google sign-in now uses OpenID Connect (authorization code flow with PKCE, state and nonce, and verified ID tokens). Existing Google accounts keep working. Google access and refresh tokens are no longer stored, and the account picker is always shown.
- The login button is now **Sign in**. When registration is on, it opens a menu with **Sign in** and **New user? Register here**; otherwise it opens the sign-in dialog directly.
- Sign-in, registration and reset forms have visible field labels, autofocus, a "Step x of 3" indicator for password reset, and errors announced to screen readers. "login" is now "Sign in" throughout the English text.
- Delete confirmations say what is being deleted, use a red **Delete** button instead of "confirm", and deleting from a paste card shows a "Paste deleted" message.
- The tag button reads "Edit tags" when you can edit them, and the editor explains how to add a tag.
- The Settings dialog is taller, to fit the new Account tab.
- Turning on **Expires** in the editor fills in 24 hours from now instead of leaving the date empty.

### Added
- Microsoft sign-in (Microsoft identity platform v2.0, OpenID Connect). The tenant is configurable with `OAUTH2_MICROSOFT_TENANT` and defaults to `consumers` (personal Microsoft accounts).
- Local username/password accounts, with Argon2id password hashing and login throttling (`PASTEFY_LOCAL_AUTH`).
- An `admin` account created on start when it doesn't exist, on both fresh and migrated databases. Its password comes from `PASTEFY_LOCAL_ADMIN_PASSWORD`. If that is unset, a random password is written to an owner-only (0600) file at `PASTEFY_LOCAL_ADMIN_PASSWORD_FILE`, and the file is deleted once the password is changed.
- `java -jar backend.jar admin set-password [--username NAME] [--stdin]` sets a local account's password from a hidden prompt or stdin. It creates the admin account if it's missing and signs that account out of its browser sessions.
- **Settings → Account** (also **Account settings** in the user menu) for local users: shows the username and email, and has **Change password**.
- Self-service registration with username, email and password (`PASTEFY_LOCAL_REGISTRATION`), limited per IP address.
- Password reset by an emailed one-time code: **Forgot password?**, then enter the code, then set a new password. Configure it with `SMTP_HOST`, `SMTP_PORT`, `SMTP_SECURITY`, `SMTP_USERNAME`, `SMTP_PASSWORD` and `SMTP_FROM`.
- Changing or resetting a password signs out the account's other browser sessions.
- Admins see a delete icon on every paste card (Explore, tags, search, profiles, folders, stars and the admin list), including anonymous public pastes.
- Any signed-in user can add, change or remove tags on public pastes, and owners on their own pastes of any visibility. This uses the new `PUT /api/v2/paste/{id}/tags`, and the paste page has a tag editor.
- New API endpoints:
  - `POST /api/v2/auth/local/login`
  - `POST /api/v2/auth/local/register`
  - `POST /api/v2/auth/local/password`
  - `POST /api/v2/auth/local/password-reset/request`
  - `POST /api/v2/auth/local/password-reset/verify`
  - `POST /api/v2/auth/local/password-reset/confirm`
- `GET /api/v2/user` now reports `local_auth_enabled`, `registration_enabled` and `password_reset_enabled`, and the signed-in local user's own `email`.
- Database: the `password_hash` column on `pastefy_users`, the `MICROSOFT` and `LOCAL` values for `auth_provider`, and a new `pastefy_password_reset_codes` table. All are added automatically when `PASTEFY_AUTOMIGRATE=true`.
- Dependency: `org.eclipse.angus:angus-mail` 2.0.3 (Jakarta Mail) for SMTP.
- README setup guides for Google, Microsoft, the admin account, registration and SMTP. `.env.example` and `docker-compose.yml` list the new settings.

### Security
- Google and Microsoft logins are protected against login CSRF and code interception. Each login uses a single-use `state` bound to the browser by an HttpOnly, SameSite=Lax cookie, plus PKCE S256 and a nonce. ID tokens are checked for RS256 signature (against the provider's JWKS), issuer, audience, `azp`, expiry and nonce.
- Accounts are matched on the provider's stable subject ID, never on email address.
- Password reset codes are stored only as SHA-256 hashes. They expire after 15 minutes and stop working after 5 wrong guesses. Reset requests don't reveal whether an email address has an account.
- Password hashes are never included in API responses.
- No secret (OAuth client secret, SMTP password or admin password) is written to the log. The generated admin password goes only to an owner-only file.

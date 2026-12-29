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
- The login button is now a **Sign in** menu with **Sign in** and **New user? Register here**.
- Turning on **Expires** in the editor fills in 24 hours from now instead of leaving the date empty.

### Added
- Microsoft sign-in (Microsoft identity platform v2.0, OpenID Connect). The tenant is configurable with `OAUTH2_MICROSOFT_TENANT` and defaults to `consumers` (personal Microsoft accounts).
- Local username/password accounts, with Argon2id password hashing and login throttling (`PASTEFY_LOCAL_AUTH`).
- An `admin` account created from `PASTEFY_LOCAL_ADMIN_PASSWORD` when it doesn't exist, on both fresh and migrated databases. Its password must be changed at first login, and the server enforces this.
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
- `GET /api/v2/user` now reports `local_auth_enabled`, `registration_enabled`, `password_reset_enabled` and `password_change_required`.
- Database: the `password_hash` and `password_change_required` columns on `pastefy_users`, the `MICROSOFT` and `LOCAL` values for `auth_provider`, and a new `pastefy_password_reset_codes` table. All are added automatically when `PASTEFY_AUTOMIGRATE=true`.
- Dependency: `org.eclipse.angus:angus-mail` 2.0.3 (Jakarta Mail) for SMTP.
- README setup guides for Google, Microsoft, the admin account, registration and SMTP. `.env.example` and `docker-compose.yml` list the new settings.

### Security
- Google and Microsoft logins are protected against login CSRF and code interception. Each login uses a single-use `state` bound to the browser by an HttpOnly, SameSite=Lax cookie, plus PKCE S256 and a nonce. ID tokens are checked for RS256 signature (against the provider's JWKS), issuer, audience, `azp`, expiry and nonce.
- Accounts are matched on the provider's stable subject ID, never on email address.
- Password reset codes are stored only as SHA-256 hashes. They expire after 15 minutes and stop working after 5 wrong guesses. Reset requests don't reveal whether an email address has an account.
- Password hashes are never included in API responses.
- No secret (OAuth client secret, SMTP password or initial admin password) is written to the log.

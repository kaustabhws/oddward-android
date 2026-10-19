# RELEASE BLOCKER: publish Oddward policies before any public release

The founder explicitly authorized skipping unpublished policies for **staging tests only** on 18 October 2026. This is temporary test configuration, not completed policy work or user acceptance.

Do not publish Oddward, distribute a public beta, or enable production registration until all items below are complete:

- [ ] Write and approve the **Terms of Use** for Oddward's actual features, operator and audience.
- [ ] Write and approve the **Community Guidelines**, including place/photo submissions, content rights, moderation, prohibited content and responsible visiting.
- [ ] Write and approve the **Privacy Policy**, reflecting the actual Firebase, Cloudflare and Neon data flows, retention, user requests and account deletion behavior.
- [ ] Publish all three as stable, publicly readable HTTPS web pages.
- [ ] Set `TERMS_URL`, `COMMUNITY_URL`, `PRIVACY_URL`, `TERMS_VERSION` and `COMMUNITY_VERSION` in the target backend environment. Version labels identify the exact rules accepted; they are not secrets or Firebase keys.
- [ ] Set `STAGING_POLICY_BYPASS=false`, deploy and verify the normal consent flow with real links.
- [ ] Verify a testing account with no acceptance must explicitly accept the published Terms/Community versions before finishing normal account setup.
- [ ] Build and test the Android release variant against the production API. Debug testing builds are not release artifacts.

## Temporary behavior

`STAGING_POLICY_BYPASS=true` is permitted by the server only when `APP_ENV=staging`. The API exposes `policies_required=false` with null policy fields. The Android debug build can then create a verified test account without the consent screen. Ordinary Android release builds reject this mode. The founder-authorized internal release APK can explicitly opt in with `-Poddward.internalTesting=true`, restricted to the exact staging API origin; it is for private device testing only. This flag defaults to false and must not be used for public distribution. The server refuses this flag outside staging.

No fake policy URLs or acceptance versions are created. The database receives no policy-acceptance rows for a testing bootstrap. Firebase verification, disabled/revoked-session checks, row ownership, request validation, idempotency and abuse limits remain active. When normal policies are configured and the flag is off, testing accounts are prompted for genuine consent.

The bypass is for developer testing. It does not establish public-release readiness, and these pages must describe implemented behavior rather than planned features.

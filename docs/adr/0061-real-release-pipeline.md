# ADR 0061: A tag publishes the real app as the latest release

Status: ACCEPTED (2026-11-22).

## Context
The landing page button "Get Outage for Android" opens `https://github.com/3akare/outage/releases/latest`. Only probe prereleases existed, and GitHub's "latest" ignores prereleases, so the link led nowhere. The release workflow named in the `release-apk` skill was never written.

## Decision
- `.github/workflows/release.yml` runs when a tag like `v1.0.0` is pushed (digits only, so `v1.0.0-rc1` does not publish). It first fails if the tag differs from `versionName` in `build.gradle.kts`, or if the keystore secret is set but a password or alias secret is empty. It decodes the optional Firebase config, runs the unit tests and lint, builds `assembleRelease`, renames the file `outage-<version>.apk` and runs `gh release create --latest`. It is not a prerelease and not a draft, so `/releases/latest` resolves to it.
- Signing reads four environment variables set from GitHub secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. `android/outage/app/build.gradle.kts` uses them when all are present. If any is missing the release build is signed with the debug key, so the release always installs. No password or keystore is in git.
- Version is 1.0.0, `versionCode` 2. (1.1.0, `versionCode` 3, on 2026-11-29: My places, Where I charge, Wi-Fi and movement clues, the Map tab keeps its view; ADRs 0063 to 0066.)

## Caveat: changing the key
Android only updates an app when the new APK has the same signing key. If the first release is debug-signed and a later one is signed with a real key (or the reverse), people must uninstall the app and install again. Their local data goes with it. Pick the real key before the first public release if you can. After that, never change it.

## After the release exists (manual, in this order)
1. Tag and push: `git tag v1.0.0 && git push origin v1.0.0`. Wait for the `release` workflow to go green.
2. Download `outage-1.0.0.apk` and run `node .kiro/skills/release-apk/scripts/apk-info.mjs outage-1.0.0.apk --version 1.0.0 --url https://github.com/3akare/outage/releases/download/v1.0.0/outage-1.0.0.apk --json`.
3. Put the four values in `web/wrangler.jsonc` `vars`: `APK_URL` (the direct link above), `APK_VERSION` (`1.0.0`), `APK_SIZE_BYTES`, `APK_SHA256`.
4. Run the `deploy-worker` workflow. Open `/install` and check the link, size and checksum.
Until step 3, `APK_URL` stays on `releases/latest`, so no link is broken.

## Alternatives
- Mark the probe prerelease as latest: rejected, GitHub ignores prereleases for `/releases/latest`.
- Require a real signing key before any release: rejected, the release would be blocked until the owner sets secrets. Falling back to the debug key keeps it installable.
- Host the APK only on the Worker: rejected, GitHub Releases already gives versioned, checksummed downloads.

## Consequences
- Push to the phone is on only if the secret `FIREBASE_CONFIG_B64` is set. Without it the app builds and runs and push stays off (ADR 0036). `PushHost.isAvailable()` already guards every Firebase call.
- The signing secrets can only be set by the owner (`.kiro/skills/release-apk/references/gradle-release.md`).

## Amendment (2026-11-29): manual run
`release.yml` also runs from the Actions tab (`workflow_dispatch`, input `version`, e.g. `1.1.0`) on main. It checks the version equals `versionName`, builds the same way and `gh release create v<version> --target <built commit>` creates the tag with the release. Used for 1.1.0 because the session's git proxy refused the tag push.
- 2026-11-29: without release secrets, builds now use the shared debug key in git (ADR 0067), not a per-machine random one.

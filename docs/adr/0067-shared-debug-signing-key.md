# ADR 0067: One shared debug signing key in git

Status: ACCEPTED (2026-11-29). The human: "I'm not putting any signing key." Amends ADR 0061 (signing fallback).

## Context
Without the four `RELEASE_KEY*` secrets the release workflow signed with Gradle's debug key. Gradle makes a new random debug key on every machine, so 1.0.0 and 1.1.0 had different keys (certificate SHA-256 `2ad651c5…` and `f5403226…`). Android only installs an update signed with the same key, so every release forced people to uninstall and lose the app's data on the phone.

## Decision
- `android/outage/app/outage-shared-debug.keystore` is committed (PKCS12, alias `androiddebugkey`, store and key password `android`, the public Android debug defaults; RSA 2048, valid 30 years, `CN=Outage Debug, O=Outage, C=NG`). `build.gradle.kts` sets it as the `debug` signing config, so local debug builds, CI debug builds and release builds without secrets are all signed with it.
- The release secrets still win when all four are set (ADR 0061 unchanged there).
- `.gitignore` files keep ignoring every other `*.keystore` and `*.jks`; only this file is allowed.
- 1.1.1 is the first release with this key. People on 1.0.0 or 1.1.0 uninstall once more; every later release installs over the previous one.

## Consequences
- Anyone can sign an APK with this key, so the key proves nothing about who built an APK. Someone could make an APK that installs over Outage if a person sideloads it from elsewhere. The download page and GitHub Releases (with the SHA-256 on `/install`) stay the only trusted source. Google Play would not accept this key; moving to Play means a real key and one more reinstall.
- Secret scanners may flag the file. It is not a secret.

## Alternatives
- Real release key in GitHub secrets: refused by the human.
- Keep the random CI key: every release forces an uninstall.

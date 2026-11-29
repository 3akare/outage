# Kiro log

Each entry says what was done and which spec, steering, hook, skill or agent shaped it.

## 2026-11-14 Steering foundation
- Created 15 steering files in `.kiro/steering/`: always (product, tech, structure, privacy, definition-of-done), fileMatch (event-time, android-background, detection, testing, copy), auto (gridwatch-lessons, demo-mode), manual (release, field-test, judge-demo, which become `/release`, `/field-test`, `/judge-demo`).
- `detection.md` references `packages/detection/README.md` with `#[[file:...]]`.
- Added `AGENTS.md` in `packages/detection/` and `modules/outage-sensor/`.
- Shaped by: master brief Part D.
- Open: `.kiroignore` write was denied by a permission rule. The human must create it (see below).
- Verified against https://kiro.dev/docs/steering/ that `fileMatchPattern` accepts an array.
- Note: AGENTS.md files in subdirectories are always loaded and ignore inclusion modes.

## 2026-11-14 sensor-android requirements and design
- Wrote `.kiro/specs/sensor-android/requirements.md` (R1 to R12, EARS) with a gap analysis and four open questions. The analysis was done by reading the brief. Kiro's Analyze Requirements tool is IDE-only and still has to be run on this file.
- Wrote `.kiro/specs/sensor-android/design.md`: state machine, three Mermaid sequence diagrams, stop decision table, SQLite data model, error handling, sensor properties S1 to S8 mapped to tests.
- Wrote `docs/adr/0001-sensor-job-timeout.md` (proposed) and the first `docs/traceability.md`.
- Docs verified: `JobParameters` stop reasons and the warning against relying on them, `BatteryManager` plug constants. Job time limit and delay figures come from community sources and are marked for probe confirmation.
- Shaped by: master brief Part F (sensor-android), `android-background.md`, `event-time.md`, `privacy.md` steering.
- Not done: `tasks.md`, because the brief requires human review of requirements and design first.

## 2026-11-14 sensor-android decisions and tasks
- Human delegated the open decisions. Resolved OQ1 to OQ4 and the plug-state re-read question in `requirements.md` and `design.md` section 12. ADR 0001 set to accepted for the probe only.
- Wrote `.kiro/specs/sensor-android/tasks.md`: 12 tasks in 7 waves with real dependencies and a Mermaid graph.
- Decisions kept inside the brief: no new dependency (JUnit4), no threshold change, no stored-data change.
- Follow-ups created: specs `station-mode`, `event-ingest` (must carry `timeQuality`), `detection-engine` (decide `LOW` confidence weighting).

## 2026-11-14 event-ingest spec
- Wrote `.kiro/specs/event-ingest/` requirements (R1 to R13, EARS, 11-item gap table), design (flowchart, four sequence diagrams, SQLite data model, error table, properties I1 to I9) and tasks (11 tasks, 7 waves, dependency graph).
- Wrote ADR 0002 (free-tier write budget: detection events written through, armed state write-behind) and ADR 0003 (server-signed install tokens against faked crowds).
- Docs verified: Durable Objects free-plan limits (100k requests, 100k rows written, SQLite-only) and Workers Free limits (10 ms CPU) from developers.cloudflare.com. These drove the write-behind design and the "no schema library" rule.
- Cross-spec effects: sensor `LOST` events are never uploaded; area-cells must expire armed state by `last_seen_ms`; detection decisions must hold counts only so delete-my-data keeps history valid.
- Human action needed before deploy: `wrangler secret put INSTALL_TOKEN_SECRET`. Task 9 revocation list stores hashed IDs for 30 days, so it needs your confirmation per the "changing what data is stored" rule.
- Analyze Requirements (IDE only) not yet run on this spec.

## 2026-11-14 station-mode spec
- Wrote `.kiro/specs/station-mode/` requirements (R1 to R10, 10-item gap table), design (flowchart, state amendments, three sequence diagrams, components, data changes, properties T1 to T7) and tasks (8 tasks, 6 waves). Wrote ADR 0004.
- Key finding: a spare phone at 100% would report a power cut as `BATTERY_FULL` under the sensor rule, so Station mode observes plug state directly through a receiver driver and keeps the Job as backup.
- Docs verified: `specialUse` foreground type has no runtime prerequisite, `dataSync` has a 6 h/24 h cap on Android 15 targets, and `BOOT_COMPLETED` cannot launch the restricted types (`specialUse` is not one). Source: developer.android.com service-types and Android 15 behavior-changes pages.
- Fixed an inconsistency found during writing: ingest's 15-minute state-event wait would delay heartbeats past the 30-minute offline rule, so Station mode shortens it to the heartbeat interval.
- Amended `sensor-android` design to point at the Station inputs. Event `source` field amends the ingest wire schema (task 1).
- Not changed: detection thresholds, stored personal data, dependencies.

## 2026-11-14 detection-engine spec
- Wrote `.kiro/specs/detection-engine/` requirements (R1 to R17, EARS, 16-item gap table, IDE steps), design (pipeline flowchart, full sweep algorithm, data model ER diagram, two sequence diagrams, numerics, settling, error table, properties P1 to P12 plus D1 to D6 mapped to named tests, generators) and tasks (18 tasks, 8 waves, dependency graph).
- Wrote ADR 0005 with every parameter the brief left open, and a computed table of the minimum drops k for Possible and Confirmed at n = 3 to 100 under the prior. The numbers came from a script run in the sandbox.
- Core design decision: decisions are a pure function of the retained event set, not of arrival order. This gives P3, P4 and P8 by construction. A late event joins the set and the sweep reruns.
- Gaps the brief had: weight undefined, conservative prior without a value, EMA unsuited to order independence, P8 clashing with an hour-of-day baseline, restore delay circular with restores, state events missing from the ingest port. All resolved or flagged in the spec.
- Amended `event-ingest` design section 9 and task 5: the port now carries `ARMED` and `DISARMED`.
- Fixed two of my own errors before commit: a sloppy horizon constant, and a performance target of 50 ms that contradicted the 10 ms free-plan CPU limit.
- Not done and cannot be done in Kiro Web: Analyze Requirements and the Correctness (property-based testing) pass. Task 15 and the "IDE steps" section tell the human what to run in Kiro IDE.
- Needs human attention: ADR 0005 values (thresholds) and the P8 reading.

## 2026-11-14 area-cells spec
- Wrote `.kiro/specs/area-cells/` requirements (R1 to R14, 15-item gap table), design (architecture flowchart, scope-selection flowchart, link, notice and scheduling sequence diagrams, public-view type, ER data model, error table, properties A1 to A12) and tasks (12 tasks, 7 waves, dependency graph). Wrote ADR 0006 (sharding, scope and link rules) and ADR 0007 (public map privacy floor of 3 members).
- Docs verified: H3 resolution table (res 8 about 0.74 km², res 7 about 5.16 km², 7 children) and the `h3-js` function list. H3 startup cost on the Worker is unmeasured and is task 2.
- Two problems with the brief's wording, fixed in the spec: (1) "fewer than 3 armed sensors" taken literally turns a cell sparse during an outage, since every phone has dropped, so "armed" for scope selection means armed in the last 24 h and open outages keep their scope; (2) per-cell Durable Objects would double requests for sparse cells, so actors are per res-7 parent.
- Amended `event-ingest` requirements R7 and design overview for parent routing. Detection engine spec unchanged.
- Cross-parent linking deferred. Manual-report hint threshold (2 reporters in 10 min) is a starting value pending the report feature.
- Human attention: ADR 0007's floor of 3 members, ADR 0006's manual-report value.

## 2026-11-14 alerts-and-light-alarm spec
- Wrote `.kiro/specs/alerts-and-light-alarm/` requirements (R1 to R11, 15-item gap table), design (architecture flowchart, alarm state diagram, ring-path and push-sending sequence diagrams, subscription ER model, pure PushPlanner, error and risk tables, properties L1 to L12) and tasks (9 tasks, 5 waves). Wrote ADR 0008.
- Docs verified: Android 14 full-screen intent limits and `canUseFullScreenIntent`, `SCHEDULE_EXACT_ALARM` denied by default, Expo push limits (100 per request, 600 per second, 4 KiB, missing channel means not displayed) and the FCM v1 requirement on Android. Sources: developer.android.com Android 14 behavior pages, docs.expo.dev push pages.
- Design decisions that follow from the docs: the alarm is event-driven (no exact alarm) and entirely native so it works offline with the app closed; alarm audio plays directly so it rings even when notification permission is denied; full-screen intent is only an optional layer.
- Amended: `sensor-android` design (LABEL event), `event-ingest` design (LABEL wire type), `station-mode` requirements (no prompt or alarm in Station mode).
- Human attention: Firebase project and FCM v1 key (external service, needs approval); subscription storage including quiet windows (stored-data change); optional `EXPO_ACCESS_TOKEN`.

## 2026-11-14 remaining specs: power-log, home-watch, onboarding, web-and-area-pages, demo-mode, field-telemetry, feasibility-probe
- Wrote requirements, design and tasks for six feature specs and the feasibility-probe Quick Spec, plus ADR 0009 (Home Watch pairing data), ADR 0010 (public index and tile-free SVG map) and ADR 0011 (field telemetry data). Added `.kiro/specs/README.md` as an index with the property ID prefixes, the cross-spec amendments and the human actions. Extended `docs/traceability.md` for every new property.
- Docs verified in this step: NERC tariff band minimums from public reports (secondary sources, not the regulator, so flagged for the human), Android inexact alarm timing (`setAndAllowWhileIdle` never early, within an hour on Android 12+ unless battery saving applies), Cloudflare Cache API notes (workers.dev behaviour still unverified, so a fallback cache is in the design), Android battery-exemption intents and Play policy, Expo location API (`getLastKnownPositionAsync`, `mocked` flag), Kiro Bugfix Spec structure and the capability table (Analyze Requirements runs in IDE and CLI; Correctness in IDE only).
- Design problems found and resolved in the specs: a station on battery sent no heartbeat so Home Watch would show "offline" during an outage (added `HEARTBEAT_ON_BATTERY`); the self-test and Judge mode would create real events (added `beginSelfTest` and `setDemoSession`, and an isolated demo engine); page views would fan out to Durable Objects (public index plus cache); a postcode cannot become a cell without a geocoding service (neighborhood list and hex grid); "Your spot only" cannot be public under the privacy floor (shown only in the legend and in labeled Judge replay).
- Open for the human: dependency approvals (expo-location, expo-camera, QR and share-card libraries), stored-data confirmations (ADR 0008, 0009, 0011), verify tariff bands and Lagos area centres, Kiro Web Schedule secret handling for the daily report.

## 2026-11-14 hooks
- Wrote 14 hook files in `.kiro/hooks/` (schema v1) and 16 dependency-free Node scripts in `.kiro/scripts/`, with 23 tests (`node --test ".kiro/scripts/test/*.test.mjs"`). Part E hooks: session-context, privacy-guard, secrets-guard, detection-tests, spec-sync (agent and command halves), paid-service-check, verify-on-stop, kiro-log (agent), push-to-main (with `confirm`), property-traceability, kotlin-check, demo-label-check, pre- and post-compaction. Extras: repo-guards (never gitignore or delete `/.kiro`, no skipped tests, ask before deleting tests or adding unapproved dependencies or Cloudflare resources) and property-suite-full (an expensive Stop hook with a `confirm` prompt). `.kiro/hooks/README.md` maps each to the brief.
- Docs verified: hook schema, `timeout`, `enabled` and `confirm` with `confirmCommand`, stdin payload fields and per-surface trigger availability (Kiro Web: Prompt Submit, Agent Stop, Session Start, Pre and Post Tool Use) from https://kiro.dev/docs/hooks/ and /types/. The exit-code rule differs between the docs and the hook tool contract, so blocks use exit 2 and post hooks report on stdout with exit 0.
- Bugs the tests found in my own scripts, fixed in the scripts and not in the tests: `verify` counted the traceability step as a real check, so unverified code looked verified and `push-to-main` pushed it; the verify fingerprint ignored the content of untracked files, so a stale "failing" result stuck; `push-to-main` ran the expensive checks before the cheap secret scan; `session-context` printed the field report name with `.md`; a budget-check false positive on property IDs like D1.
- Dogfooding: the real `push-to-main` hook refused to push my own test fixtures because they contained fake secrets as literals. The fixtures are now assembled at run time; no allow marker was added.
- Added `.gitignore` (never `/.kiro`), `.kiro/approved-dependencies.json` (the brief's stack), `.kiro/git-mode.json` (mode `main`), `docs/status.md`, `docs/session-notes.md`, and a generated property block in `docs/traceability.md`. Steering: `definition-of-done.md` (session habits) and `testing.md` (`FC_NUM_RUNS`, ID-first titles).
- Open: whether Kiro Web loads `.kiro/hooks` from the repo folder or only the workspace root; the `kiro-log` Stop agent hook could loop in a session (loop guard in its prompt; disable if it does); Kotlin Gradle task name to confirm at scaffold.

## 2026-11-14 skills
- Wrote the three Agent Skills in `.kiro/skills/`, in the format from https://kiro.dev/docs/skills/ (folder with `SKILL.md`, `name` equal to the folder, description under 1,024 characters, `references/` and `scripts/`): `oem-battery-guide`, `field-report`, `release-apk`. Index and test command in `.kiro/skills/README.md`.
- `oem-battery-guide`: wrote `packages/shared/src/oem-guide.json`, the single data source the onboarding spec (R7) reads, with sourced steps for Tecno, Infinix, itel, Samsung, Xiaomi, Pixel and other. Sources read: dontkillmyapp.com (Tecno, Samsung, Xiaomi, Google), express.ms (Infinix, Tecno, itel treated as one logic), salestrail.io (itel), Android Doze docs. dontkillmyapp.com has no Infinix or itel page (404), so those two rest on one guide each and are the weakest entries. Every entry is unverified on a device (`verified` is empty); the app labels them "General steps". Validator `validate-guide.mjs` (10 tests) enforces maker coverage, exclusive matching (O4), step rules, `battery_exemption` in every checklist, and honest verification status (O5).
- `field-report`: procedure for the daily run and `/field-test`, report template, metric definitions, failure signatures. `check-report.mjs` rejects missing sections, install IDs, H3 cells, coordinates, tokens, phone numbers and non-alias devices. `new-bugfix.mjs` writes a Bugfix Spec in the documented Kiro form (Current, Expected and Unchanged behavior in EARS) once per signature and keeps `docs/field/failures.json` (property F6). 10 tests. `field-telemetry` task 6 now reuses these scripts.
- `release-apk`: steps from preflight to published release, GitHub REST calls, smoke-test checklist (also the milestone 3 gate and the video). `preflight.mjs` blocks a release on a dirty or unpushed tree, a version that is not above the last tag, an EAS profile that would build an `.aab`, forbidden permissions, secret files in git, missing `.gitignore` lines, and failing tests. `apk-info.mjs` reads the ZIP directory with no SDK, detects v1 and v2+ signing markers, and prints size, SHA-256 and the Worker vars for the install page. 10 tests.
- Docs verified: Agent Skills format; Kiro Bugfix Spec format; EAS APK build (`android.buildType: apk`), remote version source and autoIncrement; EAS free plan limit (30 builds a month, 15 iOS at most, lower-priority queue, per Expo's changelog; one other source says 15 Android, so the skill tells the agent to confirm on expo.dev/pricing).
- Not verified: the exact `eas build` and `eas env` flags (the skill says to confirm with `--help`); signature validity of a real APK (needs `apksigner`); every OEM step on a real phone.
- Fix found while testing: the release preflight did not catch background location enabled through a plugin option; the check and its test were corrected.
- `.kiroignore` is still blocked by a permission rule (deny fs_write matching `.kiroignore`, source `kiro-scope:kiroignore`), even after the human asked for it. The agent did not use a shell write to get around it. The intended contents are in `docs/kiroignore.suggested` for the human to rename.
- Steering `/release` and `/field-test` now point at the skills.

## 2026-11-14 agents, MCP, Power, spec-lint
- Custom agents in `.kiro/agents/` (JSON plus `prompts/*.md`): `sensor-engineer` (Kotlin only, writes limited to `modules/outage-sensor/**`), `detection-auditor` (read-only, ends with `VERDICT:`), `pitch-writer` (writes only README, `docs/pitch/**`, `.commit-message.txt`; claims register checked by `claims-check.mjs`). The first two are pinned to `claude-opus-4.8`; reasoning effort is set per model in `.kiro/settings/cli.json` because there is no per-agent effort field. 33 tests.
- MCP in `.kiro/settings/mcp.json`: `cloudflare-docs` and `context7` (no auth, both answered live through `mcp-check.mjs`), `github` (issues toolset, read-only, disabled until `GITHUB_MCP_TOKEN` exists). Rejected the Cloudflare API server (can change resources) and Neon (no Postgres). `mcp-check.mjs` and `mcp-call.mjs` are the dependency-free clients; 13 tests. Details in `docs/mcp-servers.md`.
- `powers/grid-sensing/`: Agent Plugin with three skills and a context7 `mcp.json`; 24 tests including a sync check against the repo copy of the OEM guide.
- `spec-lint.mjs`: cross-document checks for specs, tasks, ADRs, steering and the traceability table. It found a real gap (the web design had no data model; added section 13). Writing its tests found a bug in `parseDeps`: mixed lists such as "1, 2, `spec` 3" were not split. Fixed in the script.
- Removed `license: MIT` from skill front matter: the human has not chosen a license.
- `.kiroignore` is still denied for the agent; contents remain in `docs/kiroignore.suggested`.
- Not verified: that Kiro Web loads repo agents or MCP when the project root is `/projects/sandbox`; that Kiro accepts hyphenated MCP tool names; the github server (a bad token returned HTTP 400, as expected).

## 2026-11-14 probe scaffold (feasibility-probe task 1)
- Created `tools/probe/app` (Expo SDK 58 from the official `blank-typescript` template; versions come from the template, not from memory), `worker` (Wrangler, `ProbeStore` Durable Object with a `new_sqlite_classes` migration, doc URL in the config), `analyze` (Vitest). `wrangler deploy --dry-run` parses the config; `expo-doctor` passes 20/20; typecheck passes in all three.
- Removed from the template: `LICENSE` (no license chosen), `expo-status-bar` (not on the approved list), iOS config, `favicon`. The template's `AGENTS.md` stays: it tells agents to read the versioned Expo docs, which fits the steering.
- `create-expo-app` failed on `/root/.expo` in the sandbox; setting `HOME=/tmp/h` fixed it.
- Lint is not set up: `eslint` needs the human's approval. Root scripts added: `probe:install`, `probe:typecheck`, `probe:test`. `npm test` is unchanged and needs no install.
- Consequence for tasks 5 and 6: `android/` is generated by prebuild and git-ignored, so the Kotlin sensor must be a local Expo module or config plugin.

## 2026-11-14 license and linter (human decisions)
- License: the human asked for a license that lets people view the project during the hackathon only (no cloning or any use), and afterwards not public at all. Wrote `LICENSE` (custom, view-only, ends when the owner makes the repo private). Root `package.json` has `"license": "SEE LICENSE IN LICENSE"`. Risks recorded, not decided: (1) a secondary source describing Kiroween 2025 says a public repo with an OSI-approved open source license was required; the 2026 rules page returned 403 here, so the 2026 requirement is unverified, and a view-only license is not OSI-approved; (2) GitHub's terms allow forking a public repo whatever the license says; (3) a license cannot make the repo private. That is a repo setting the human changes after judging. This is not legal advice.
- Linter: Biome 2.6.7 (exact pin) at the repo root, `biome.json`, scripts `lint`, `typecheck`, `format:check`. Chosen over ESLint plus Prettier: one dependency, one config, lints `.mjs` and `.ts`. Trade-off: no React Native specific rules (`eslint-config-expo`). Reconsider for the real app if that matters. `.kiro/approved-dependencies.json` updated; eslint, typescript-eslint, prettier are no longer pending.
- First lint run found 4 errors and 4 warnings in my own scripts: assignments inside conditions in `detection-audit.mjs`, a `forEach` callback that returned a value, a comma operator in a test, four unused imports. All fixed; tests still 147 pass. `useTemplate` is off (style only), `noTemplateCurlyInString` is off in tests (they hold literal `${VAR}` on purpose).

## 2026-11-14 license changed to MIT
- The human replaced the view-only license with MIT "for now". `LICENSE`, root `package.json`, `plugin.json` and the `license: MIT` front matter of all six skills now say MIT again. The view-only text is in git history (`a8a8dd8`). MIT is OSI-approved, so it also removes the Kiroween eligibility doubt noted in the entry above. MIT allows anyone to copy and use the code: making the repo private after judging does not withdraw copies already taken.

## 2026-11-14 probe checklist (feasibility-probe task 2)
- Wrote `docs/probe-checklist.md`: gate, rules (alias only, own phones), phone matrix, common setup, the exemption procedure (M4), steps for M1 to M14 with pass criteria, a per-phone log sheet, and a list of what the app must offer.
- Decisions made while writing it, now recorded in the design: tester notes use `cond:`, `setting:`, `step:`, `problem:` prefixes so the analysis can group rows; `UPLOAD` rows carry `durationMs` and `network` for M13; M14 needs a mismatch counter on the debug screen. Task 7 now lists these.
- The checklist is written before the app exists. Button names follow requirement R4 and may differ slightly. Nothing in it has been run on a phone.

## 2026-11-14 stack change: native Kotlin (ADR 0012)
- Human decision: the whole app is native Kotlin; Expo, React Native, EAS and the Kotlin Expo Module are removed, with nothing of the old stack kept. Written down in `docs/adr/0012-native-kotlin-android-app.md`. The gate ADR moves to 0013.
- Why it works here: the sandbox can compile Android. `.kiro/scripts/android-sandbox.sh setup` installs SDK 36 and build-tools 36.0.0 into `/projects/sandbox/.toolchain` (outside the repo); `gradle <dir> <tasks>` builds with the right environment. First run found three sandbox problems, now documented in the script: `/tmp` is cleared between commands, `/root` is read-only so `sdkmanager` failed with "IO exception while downloading manifest" until `ANDROID_USER_HOME` and `user.home` pointed at a writable folder, and `jvmToolchain(17)` failed because the sandbox only has JDK 25 (removed; `compileOptions` targets Java 17).
- Verified by running: `tools/probe/android` (AGP 9.2.1, Gradle 9.4.1, built-in Kotlin, minSdk 26, target 36) passes `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` and produces an 872 KB debug APK. Not verified: the APK on a phone; the GitHub Actions workflows (written, never run); the Gradle wrapper's behavior on CI.
- CI: `.github/workflows/android.yml` (compile, test, lint, upload the APK, publish on a `probe-v*` tag) and `.github/workflows/checks.yml` (Biome, tests, spec-lint, probe Worker and analysis). Action versions read from the GitHub API today (checkout v7, setup-java v6, setup-gradle v6, upload-artifact v7, setup-node v7).
- Specs rewritten for Kotlin by three parallel sub-agents plus me (alerts, station-mode, onboarding, home-watch, power-log, demo-mode, field-telemetry, detection-engine, event-ingest, area-cells, web pages, sensor-android, feasibility-probe). Findings that were not in the ADR: Demo mode plays a precomputed `unplug` track instead of running the engine (added to the replay type in the web design); the phone aggregator for field telemetry is Kotlin; `I7_uploader_convergence` is now a JUnit test with a seeded random failure pattern because fast-check has no Kotlin equivalent; platform `LocationManager` replaces `expo-location`.
- Push consequence (needs the human): FCM HTTP v1 takes one message per request and the Worker free plan allows about 50 outgoing requests per invocation, so about 45 pushes per invocation instead of thousands. FCM topics would remove the limit but move quiet hours onto the phone. Recorded in ADR 0008; undecided.
- Tooling updated: dependency guard now checks Gradle coordinates and plugin ids against `.kiro/approved-dependencies.json` (`gradleAllowed`, `gradlePluginsAllowed`); `kotlin-check` and `verify` run the Gradle tests through the sandbox script; privacy scan rules use Kotlin and Android APIs; the release skill is rewritten for a tagged Gradle build on GitHub Actions with signing secrets (`release-apk`, preflight tests rewritten); the field-report check blocks FCM registration tokens; the `sensor-engineer` agent now owns `apps/android/**` and `tools/probe/android/**`.
- Removed: `tools/probe/app` (Expo scaffold), `modules/`, `.expo` ignores, EAS references. `rg` for Expo, React Native, EAS, prebuild, Metro, `.tsx`, `apps/mobile`, `modules/outage-sensor` finds only this log and ADR 0012, and one rejected alternative in ADR 0008.
- Verified on GitHub: run on commit dcb78de passed both workflows (`checks`: Biome, 148 tests, spec-lint, probe packages; `android`: compile, unit test, lint, APK uploaded). Probe task 1 is done. The release-to-GitHub step (tag `probe-v*`) has not been exercised yet.

## 2026-11-14 Kiro loading tested live
- Problem: Kiro Web treats `/projects/sandbox` as the project root, and the repo's `.kiro` sits one level down, so the hooks were never seen.
- Fix: `.kiro/scripts/link-workspace-root.sh` links `steering`, `hooks`, `skills`, `agents`, `specs` and `scripts` into `/projects/sandbox/.kiro` (relative links; Kiro's own `settings` folder is left alone).
- Live results after linking:
  - Steering: the five always-on files (tech, structure, product, privacy, definition-of-done) were injected into the next turn.
  - Hooks: real tool calls were blocked by `secrets-guard` (an AWS-key-shaped string), `privacy-guard` (`RECORD_AUDIO` in a manifest), `test-guard` (`it.skip`) and `evidence-guard` (`.kiro/` in a `.gitignore`). None of the four files was written.
  - Skills: `field-report`, `oem-battery-guide` and `release-apk` loaded from the linked folder. `release-apk` preflight ran and correctly failed on the missing `apps/android` build files and `release.yml`.
  - Agents: `detection-auditor` returned `VERDICT: NOT APPLICABLE YET` (no engine yet). `sensor-engineer` respected the gate (no ADR 0013 yet, so probe work only), picked probe task 5, named its build command and its write scope. `pitch-writer` separated provable claims from unproven ones and wrote nothing.
- Found while testing: links changed in the middle of a turn are not picked up until the next message. Removing and re-adding the links mid-turn left the hooks unloaded for the rest of that turn.
- Correction: I said earlier that the custom agents were not loaded. That was wrong: this session's agent list already included all three.
- Not covered: MCP from `.kiro/settings/mcp.json`. Kiro denies writes to the root `.kiro/settings`, so `mcp-call.mjs` stays the route here; both servers answered live earlier today. Not yet observed: the Stop hooks (`verify-on-stop`, `kiro-log`) and the PostToolUse checks.

## 2026-11-14 probe analysis library (feasibility-probe task 3)
- `tools/probe/contract/` holds the one log format (README and `sample-export.json`) that the phone, the Worker and the analysis share. Each side's tests read the sample, so a format change breaks the others.
- `tools/probe/analyze`: parse and validate exports (duplicates from retried uploads dropped, bad rows reported, never guessed), segments (reboot, app restart), a step walk for armed time while charging per condition and per exemption state, M2 and M6 pairing with a 10-minute limit (misses and extra starts are reported), M5 restart gaps, plug lag, nearest-rank percentiles, the gate and the kill criterion, Markdown reports, and `src/cli.mjs`.
- Tests: 12 Vitest tests including PR1 to PR5 and the shared sample, whose numbers were worked out by hand first (0.9494 armed ratio, 15 s, 2 s, 30 s). A test-helper bug (the boot number was ignored) was found by the PR3 test and fixed in the helper.
- Decision made inside the spec's limits, flagged for ADR 0013: the delay gate uses p95 pooled over all phones with at least 20 replugs, and the worst single phone's p95 is printed next to it. Whether the gate should use the worst phone instead is the human's call.
- `@types/node` is not approved, so the library uses no Node APIs; only the `.mjs` wrapper reads and writes files. Node 22.23 runs the `.ts` imports directly.
- Not verified: real phone logs. The rule that the time before an app restart counts as not armed depends on the app logging `SESSION restart` when its process comes back (task 5).

## 2026-11-14 probe Worker (feasibility-probe task 4)
- `tools/probe/worker`: `POST /probe/events` and `GET /probe/export`, both behind `Authorization: Bearer <PROBE_TOKEN>`. The check is constant-time: both values are hashed with SHA-256, then compared with `crypto.subtle.timingSafeEqual` (https://developers.cloudflare.com/workers/examples/protect-against-timing-attacks/). With no secret set, the endpoint answers 503 and is never open.
- One SQLite-backed Durable Object stores the rows, keyed on `(alias, id)`, so a retried upload is stored once. Validation follows the contract: aliases only, flat fields up to 2,000 characters, at most 500 rows and 1 MB per request. A bad row refuses the whole batch, so the phone keeps it and sends it again.
- The routes live in `src/handler.ts`, which has no runtime imports and is tested with an in-memory store (5 tests). `src/index.ts` is the Durable Object.
- The task said "tests with a local Wrangler run". `wrangler dev` is a server, and the sandbox refuses to start servers. Wrangler's `createTestHarness()` (https://developers.cloudflare.com/workers/testing/test-harness/get-started/) runs the real Worker and SQLite object inside a test that exits. Two integration tests pass: insert, harmless retry, export identical to the shared sample, and the token required. No new dependency: `createTestHarness` ships in `wrangler`, and `vitest` was already approved.
- Not done, needs the human: deploying (`wrangler deploy`) and setting `wrangler secret put PROBE_TOKEN`. Both need a Cloudflare account login. The Worker is removed after the gate decision (task 10).

## 2026-11-14 probe Android app (feasibility-probe tasks 5, 6, 7)
- `tools/probe/android`: plain Views, platform classes only, no libraries.
  - Task 5: `ProbeJobService` uses the charging constraint and never finishes. `onStopJob` records the stop reason (API 31+), plug, battery, standby bucket, exemption, screen state and both battery sources (M14) before anything else. One second later it re-reads the plug (M6) and re-queues the job only if none is pending.
  - Task 5: `Scheduler` builds the persisted job and runs the M8 test. The docs say an expedited job may only use network, storage-not-low and persistence constraints, so a refusal is expected. The probe records what each phone does, then cancels the test job.
  - Task 5: `ProbeLog` (SQLite, written synchronously), `ProbeApp` (logs `SESSION start` or `restart`, which the analysis needs), and `Facts` (every API guarded by level).
  - Task 6: `ReferenceService` is a `specialUse` foreground service. Its power receivers log the time the broadcast arrived and the plug now and one second later. A switch turns it off. `AlarmTest` arms one ring: the next job start plays the default alarm sound with the alarm usage for 10 seconds (M9).
  - Task 7: `MainActivity` shows every checklist button and the debug lines (live armed ratio, counters, M8, M12, M14, last 50 rows). `Uploader` sends batches of up to 500 over `HttpURLConnection`, marks rows only after a 200, and logs `UPLOAD` rows (M13). Export uses the system file picker, so no storage permission is needed.
- Every Android API was checked first, using the Context7 Android reference and developer.android.com. The URLs are in the code comments.
- A small JSON encoder and parser (`Json.kt`) avoid both a new dependency and the platform `org.json`, which is a stub in JVM tests.
- Verified by running:
  - The build passes compile, 6 JUnit tests and Android Lint with 0 errors (`.kiro/scripts/android-sandbox.sh gradle tools/probe/android ...`).
  - `PR6` checks that the on-phone armed ratio equals the analysis result on the shared sample (0.9494).
  - `PR7` checks that the export file reproduces the shared sample byte for byte.
  - The APK is 0.9 MiB with a v2 signature (debug key), checked with `apk-info.mjs`.
- Lint: fixed the missing icon, and marked the battery-exemption request (deliberate for a sideloaded probe) and a static-context false positive as intended, with reasons. Left as warnings: the SDK 36 target and Gradle 9.4.1 (the versions ADR 0012 pinned), and the backup attribute.
- `docs/probe-checklist.md` updated to the real buttons: alias, URL and token boxes; `Stop alarm`.
- Committed as one commit for tasks 5 to 7, because the three depend on each other and an intermediate commit would not build.
- Not verified: anything on a phone, including whether the job, receivers, foreground service and alarm behave as intended. That is task 8. `MainActivity` uses the deprecated `startActivityForResult`, because the replacement needs AndroidX.

## 2026-11-14 probe release, export only
- Human decisions: publish the probe APK as a GitHub pre-release so it installs from a link on the phone; collect results with `Export file` only, with no Worker for now. The checklist now has an "export only" mode and install steps. The Worker code stays tested but is not deployed, so no `PROBE_TOKEN` is needed yet.
- Release: tag `probe-v0.0.1` (matches `versionName`) triggers `.github/workflows/android.yml`, which builds, tests and lints, then attaches `outage-probe-debug.apk` to a pre-release. Debug-signed: a later probe build with the same debug key installs over it only if built on the same runner key; if Android refuses the update, uninstall first (the log rows on the phone are lost, so export before).

## 2026-11-14 gate amended for the hardware available (ADR 0013, PROPOSED)
- The human has only a Samsung, no other testers, and no control over grid power. Human decisions, recorded in ADR 0013:
  - Samsung counts for the maker check.
  - The 12 hours of charging may add up over several days.
  - The 20 plug-ins may include an emulator run.
  - The Samsung runs in "everyday mode" (set up once, then normal use, export now and then).
- Tecno and Infinix stay an open risk.
- `tools/probe/analyze` gate code changed (maker check renamed to `oem`; the summary prints whether Tecno or Infinix was tested). New test "PR5 amended gate": three 4-hour days in separate boots add up to 12 h and pass. 13 tests pass.
- ADR 0013 now exists as PROPOSED, with the amendment only. The `sensor-engineer` prompt now waits for `Status: ACCEPTED` with a Result section, so the ADR existing no longer opens the sensor work early.
- The checklist's Samsung steps are taken from `oem-guide.json` (dontkillmyapp.com/samsung), not written from memory.

## 2026-11-14 emulator run (ADR 0013 decision 3)
- `.github/workflows/probe-emulator.yml` (started by hand, free on a public repo) builds the probe, enables KVM, boots an Android 15 emulator and runs `tools/probe/emulator/scenario.sh`:
  - one long charge;
  - 20 replugs;
  - 5 plug-ins after a forced Doze;
  - a long charge with the battery exemption;
  - one alarm test.
- The charger and Doze are faked with `dumpsys battery` and `deviceidle`, the commands Android's testing docs describe. After each scripted tap the script goes to the home screen and turns the screen off, so the app is not the visible app while it is measured. The database is pulled with `run-as` (debug build), converted to the contract export by `db-to-export.py`, and analysed. The report goes into the run summary and an artifact.
- The probe gained an automation path: `am start` extras do what the tester's taps do, and the path is ignored unless the build is debuggable.
- Limit, stated in ADR 0013: stock Android only. No maker battery manager, and no real Doze timing.

## 2026-11-14 emulator smoke runs: two fixes and one finding
- Run 1 hung at boot. `avdmanager` and the emulator looked in different AVD folders. Fixed with `ANDROID_AVD_HOME` and a 300 s boot timeout.
- Run 2 (`dumpsys battery set`): apps saw AC, but JobScheduler recorded "Considered charging: false", so the job never started. The scripted notes were also lost, because `am start` without `--activity-single-top` does not deliver extras to an open activity. Fixed: the charger is now driven through the emulator's battery hardware (`adb emu power`), and taps use single-top.
- Run 3 (Android 15 emulator, short time scale) gave real results:
  - **M8 confirmed:** "IllegalArgumentException: An expedited job can only have network and storage-not-low constraints".
  - **Broadcasts:** the reference logger saw every plug change (26 in, 27 out).
  - **Job vs broadcast:** the job stops about 0.44 s before the app receives the power-disconnected broadcast, and starts about 0.44 s before power-connected.
  - **Finding to verify, not a fact yet:** with emulated AC and the level rising from 41% to 89% over 16 minutes, the charging-constraint job never started. It started first at about 90%, then right away on plug-ins at 91% and 93%. JobScheduler keeps "power connected", "battery charging" and "considered charging" apart (`dumpsys jobscheduler`). I could not confirm the rule from the docs. If real phones behave the same, the job alone misses cuts below 90% and Station mode's receivers become the main sensor. The next emulator run tests this directly (plug-ins at 55% and at 92%), and the Samsung run will show it on real hardware.
- **Analysis bug found:** pairing used row ids, but the reference `PLUG` row is written 1 s late with the earlier time, and the job can react before the broadcast. Fixed:
  - rows are now put in time order within a boot (`timeOrder`, TypeScript and Kotlin);
  - pairing accepts a job event up to 10 s before the reference event, with a negative delay.
  - New tests: TypeScript PR4, Kotlin PR6. 14 TypeScript and 7 Kotlin tests pass.

## 2026-11-14 full emulator run (94 min)
- Run 5 passed (after fixing a `set -e` bug in my own script, found when run 4 stopped after 45 minutes). The report is in `docs/probe/2026-11-14-emu-api35.md`, and the findings are in ADR 0013 "Interim findings".
- Main result: once armed, the job sees an unplug within about 0.4 s. Arming after a plug-in took about 992 s (16.5 min) on the emulator, so short charges are mostly unarmed. That corrects my earlier "starts only at 90%" reading: the 90% start in run 3 also came about 985 s after plug-in.
- Not known: whether real phones share this delay (the emulator has no charging current). The Samsung run decides it.

## 2026-11-14 start of event-ingest and detection-engine (human: "Go")
- Human decisions: start `event-ingest` and `detection-engine` while the probe waits for the Samsung data; keep the ADR 0005 detection parameters ("cautious for now, adjust later with real data"). Recorded in `.kiro/specs/README.md` and ADR 0005.
- event-ingest task 1: npm workspaces `packages/*` and `workers/*`; `@outage/shared` (h3-js, Vitest, fast-check) and `@outage/api` (Wrangler, `AreaActor` SQLite Durable Object, `config.ts` with the design section 4 tunables). Typecheck, lint, 2 smoke tests and a Wrangler dry run pass. Root `npm test` now also runs the workspace tests.
- Hook finding: the dependency guard treats a shell redirect that follows a bare package-install command (stderr to stdout) as a package name. I ran the command without the redirect and did not edit the guard. Fix proposed to the human (ignore shell redirections when parsing), with a regression test.

## 2026-11-14 dependency guard fix (human approved)
- `guard-repo.mjs` now stops reading package names at a shell redirection, so a bare install followed by a redirect no longer asks. An install of a real package followed by a redirect still asks. Regression tests added in `hooks.test.mjs`; the test fails on the old guard and passes on the new one (24 hook tests pass).

## 2026-11-14 app-shell spec and Compose approval (human)
- Human approved Jetpack Compose with Material 3 and asked for the missing app-shell spec. Recorded in `.kiro/approved-dependencies.json` (Compose BOM, ui, foundation, material3, the Compose compiler plugin, and the activity and lifecycle bridges; no navigation library), `tech.md`, ADR 0012, and the specs that had "Compose needs approval".
- New spec `.kiro/specs/app-shell/` (requirements R1 to R9, design with router, feature slots, delete registry, theme and status style, tests AS1 to AS8, 8 tasks). Gap it fills: no spec owned the home screen, navigation, settings, delete-my-data, theme or icon. Listed in `.kiro/specs/README.md` and `docs/traceability.md`. spec-lint passes.

## 2026-11-14 event-ingest tasks 2 to 5 and 7 to 9 (parallel sub-agent, checked by me)
- Built by a sub-agent from the `event-ingest` spec, ADR 0002, 0003 and 0006, and the `alerts-and-light-alarm` LABEL amendment. Cloudflare and fast-check APIs were confirmed with the docs servers.
- Code:
  - `packages/shared`: strict hand-written wire validator and H3 helpers, with contract fixtures in `fixtures/ingest/`.
  - `workers/api`: HMAC install token; register, events and delete handlers; event time computed from receive time; routing by res-7 parent.
  - Area actor: SQLite idempotency, token bucket with detection first, write-behind armed state with budget shedding, `DetectionPort` with a no-op implementation.
  - Registry actor: revocation set and daily counters.
- Verified by me after the sub-agent:
  - 19 shared tests and 52 Worker tests pass, including I1 to I6, I8 and I9.
  - The Wrangler test-harness integration test runs the real Worker and both actors.
  - Typecheck and Biome are clean.
  - Fixes: `fast-check` added to `workers/api` dev dependencies; the test script sets a writable `XDG_CONFIG_HOME`, because wrangler wrote to read-only `/root/.config`.
- Decisions beyond the spec (sub-agent notes): reject code `BAD_FIELD`; free-text fields limited to `[A-Za-z0-9_.:-]{1,40}`, so no coordinates or sentences fit; DISARMED wins ties; a registry actor with a 15 s revocation cache that fails closed with 503. ADR 0003 has an addendum on revocation storage.
- Open for the human: the register limit (R2.5) reads `cf-connecting-ip` only to hash it into an in-memory key, never stored or logged. The design says the Worker never reads IP. Keep it, or drop the limit?
- Not done: task 6 (Kotlin uploader), task 10 (app wiring), task 11 (docs and load run).

## 2026-11-14 app-shell tasks 1 to 8 (parallel sub-agent, checked by me)
- `apps/android`: Gradle project (AGP 9.2.1; Compose compiler plugin 2.2.10, matching the Kotlin plugin version that the AGP 9.2.1 POM depends on; Compose BOM 2026.06.01, Material 3). It contains the router with deep links, the four-tab shell (Home, Log, Area, Settings) with Coming-soon slots, Home (sensor state, spot status with its age, Offline and Simulated labels), Settings with Delete my data (pending server delete, retried at start), the theme, the status style table, vector icons, the adaptive and monochrome launcher icon, English strings and an optional Pidgin pack. The CI workflow gained an `app` job.
- Version note: the newest stable Compose BOM (2026.09.00), activity 1.13 and lifecycle 2.11 need compileSdk 37. `tech.md` fixes compileSdk at 36, so the build uses the previous stable versions.
- Verified by me: `.kiro/scripts/android-sandbox.sh gradle apps/android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` passes; 38 JUnit tests (AS1 to AS7), 0 failures; lint 0 errors and 17 warnings. Not verified: the screens on a device. AS8 is a checklist step.
- One `privacy-guard:allow` marker on the privacy-notice string in `strings.xml` (it contains the words "phone number" and "email"; reviewed false positive, to confirm with the human).
- Found by the agent-config test: `pitch-writer` preloaded `docs/kiro-log.md`, which has grown past the custom-agent resource budget. It now reads the log on demand (its prompt already says so); the test now checks that instead.
- Open for the human: the `ACCESS_NETWORK_STATE` permission (normal, no prompt) for the Offline label; the area cache stores a `simulated` flag; whether to move to compileSdk 37.

## 2026-11-14 parallel batch: area-cells, web pages, onboarding and alarm strings (sub-agents, checked by me)
- area-cells:
  - Task 1: confirmed that ingest already routes by res-7 parent.
  - Task 2: H3 bit helpers in `packages/shared/src/h3.ts`, tested against `h3-js` on 10,000+ random cells and all pentagons.
  - Tasks 3, 7 and 8: membership and moves (A10), neighbour notices (A6), and the public view with its 3-member floor and "3+" phones (A8), in `workers/api/src/area/`.
- web-and-area-pages:
  - Tasks 2, 4 and 6: page kit with escaping and per-response CSP nonces (W8); status derivation and page renderers (W1, W2 pages part, W3, W9); SVG map.
  - Task 3: catalog schema and generator. Every centre comes from a Nominatim (OpenStreetMap) page with its URL, and `checkedBy` is empty, so no area is listed until a person checks it (W7). Lekki is left out because no verifiable centre was found.
  - Task 5: Cache API wrapper with an isolate fallback (W4), built but not ticked; it needs a deployed-domain check.
- onboarding:
  - Task 3: `OnboardingFlow` state machine with a persisted record (O1, O3, O7, O8).
  - Task 4: OEM guide matching (O4, O5). The single `oem-guide.json` is copied into the app assets by a Gradle task, so there is no second copy in git.
- alerts task 2: prompt, alarm and push strings plus a missing-key checker (L12).
- Verified by me:
  - `workers/api`: 126 tests, typecheck and Biome clean.
  - `packages/shared`: 24 tests.
  - `apps/android`: build, 71 JUnit tests, lint 0 errors.
  - spec-lint: 0 errors.
- Detection engine (separate, not in this commit): 126 of 128 tests pass. `D5_settle_equivalence` fails (seed 1989584878), so it stays uncommitted until fixed.
- Open for the human: a person must check each catalog centre; whether a scope that stops being public sends a "normal" notice; whether a move keeps the phone armed; the re-onboarding skip rule.

## 2026-11-14 property-suite-full hook crash fixed
- The `property-suite-full` Stop hook crashed with `ENOENT scandir 'packages/detection'`. Kiro Web runs hooks from the workspace root (`/projects/sandbox`, through the `.kiro` links), one level above the repo, and one path in the script was relative to the current folder instead of the repo root. The script now uses `ROOT`, as every other hook does. A regression test runs the hook from another folder; it fails on the old script and passes on the new one (25 hook tests pass).
- This is a crash fix, not a change to what the hook checks.
- When the hook runs again it will report the 2 known `D5_settle_equivalence` failures in the uncommitted detection work. That result is correct, and the work stays uncommitted until it is fixed.

## 2026-11-14 detection engine: D5_settle_equivalence fixed
- Root cause: settle archived a restored outage as soon as its restore time was older than the cut, but the property (and the design's horizon rule) keeps every outage whose start + 12 h is still inside the horizon. The settled run therefore lost an outage that the unsettled run still reported. Shrunk counterexample: 3 installs, one 2-minute outage, 13 h after the last event, 2 chunks.
- Fix: `closeAt` in `settle.ts` now returns start + 12 h for every closed outage. This keeps the cut away from such outages and archives them only once they are fully past. No threshold changed.
- Also kept two earlier uncommitted edits: `outputs.decisions` lists live decisions only, and `closeExpired` runs before `finalizeDays` in the sweep.
- Added the regression test `test/d5-regress.test.ts` (D5_settle_equivalence). Removed the scratch files `dbg.test.ts` and `dbg2.test.ts`, which had no assertions. Fixed a Biome error in `levels.test.ts`. Ticked tasks 3 to 14 of detection-engine.
- Verified: 127 detection tests pass three runs in a row, detection-audit 0 errors, traceability check clean, typecheck and lint clean.

## 2026-11-14 D5 merge gates run
- Ran the four gates on work/detection-d5: D5_settle_equivalence passes, detection-audit has 0 errors (2 warnings), traceability --check is clean, `npm test` passes (150), typecheck and lint are clean.
- Detection engine tasks 3 to 14 are merge-ready. Not pushed; the human decides the merge.

## 2026-11-14 area-cells task 4: router and scope selector
- `workers/api/src/area/scope.ts`: `selectScope` (CELL if 3 or more recently armed members, else the linked group if it has 3, else the parent), `routeScopes` (cell, group, parent), `pinnedScopes` and `cellStatus`. An open outage touching the cell wins and shows from its own scope; a CONFIRMED at CELL precision for a cell under 3 recently armed members is shown as POSSIBLE.
- Tests A1, A2, A3 in `workers/api/test/area-scope.test.ts` (property tests). Ticked tasks 3, 7 and 8 as well: their code and tests (A10, A6, A8) already existed and pass. Group key is the smallest cell, so it does not depend on insertion order.

## 2026-11-14 area-cells task 5: linking
- `workers/api/src/area/links.ts`: co-outage counts from private per-cell drop records (one count per outage per pair, same parent only, trailing 7 days), `linkedPairs`, `groupsFromLinks` (connected components, sorted), `diffLinks`, `planGroups` (create or retire GROUP engines), `pruneRecords`.
- The link table is a pure function of the outage records, so no stored link state is needed to stay correct; storage in task 10 is a cache. Records with one key merge by earliest start and largest per-cell drop count, so replays do not double count.
- Tests A4, A5 in `workers/api/test/area-links.test.ts`. Window edge: an outage exactly 7 days old still counts.

## 2026-11-14 area-cells task 6: hints wiring
- `workers/api/src/area/hints.ts`: `buildContext` turns the neighbor table, local cell levels and linked cells into the engine `Context`; `manualHint` passes a manual-report count only for 2 or more distinct installs (R8.2), zero until the later spec (R8.3). Notices older than 12 hours give no hint.
- Test A7 in `workers/api/test/area-hints.test.ts` runs the real engine: with k below 3 here and in every hinting scope, no decision or push is CONFIRMED. A positive case shows a neighbor with k = 6 raises k = 3 to CONFIRMED, named NEIGHBOR.
- `workers/api/package.json` now lists `@outage/detection` (this repository's own workspace package, already in `.kiro/approved-dependencies.json`); lockfile updated offline. No external dependency added.

## 2026-11-14 area-cells task 9: reducer, scheduling, push de-dup, delete
- `workers/api/src/area/reducer.ts`: pure `reduce(state, input, cfg)` for EVENTS, TICK, NOTICES, REMOVE and DELETE. It updates members (synthetic MOVED disarm), routes to cell, group and parent engines, defers state-only batches until a detection event or the flush interval, sets the alarm for the flush or for an open outage reaching 12 hours, builds co-outage records, links and groups, plans notices, builds public views, and de-duplicates pushes.
- `workers/api/src/area/pushes.ts`: per-cell episodes (union of overlapping outage intervals), at most one CONFIRMED and one RESTORED per episode. `links.ts` gained `coalesceOutages` so one blackout seen by several scopes is one co-outage.
- Tests A9, A11, A12 in `workers/api/test/area-reducer.test.ts`, plus R11.4 and R11.5 checks. Pass at 2000 runs.
- A12 found a real gap: hints from the previous evaluation lag behind the batch cuts (seed 1278203691). Fix and its trade-off in ADR 0014 (PROPOSED, needs the human); both shrunk cases are pinned as a regression test.

## 2026-11-14 area-cells task 10: Durable Object shell
- `workers/api/src/area/model.ts`: `AreaModel` holds the reducer state, is the `DetectionPort` for `AreaCore`, and collects notices, removal requests and pushes. `toRows`/`fromRows` store it as rows; engine states are split into 16 install buckets and only changed rows are written (R13.3).
- `SqlModelStore` in `area-store.ts` (one `area_model` table, writes in `transactionSync`). `AreaActor` builds the model from `ctx.id.name`, loads ring-1 neighbors with `h3-js` in `blockConcurrencyWhile` (skipped if the library fails), sends notices and removals to other area actors, deletes at once on delete-my-data, and keeps one alarm for the ingest flush, retention, the reducer tick and the model flush. New RPCs: `receiveNotices`, `removeMember`, `publicViews`. Cloudflare APIs checked on developers.cloudflare.com (limits, SQLite storage, state, id).
- Tests: `workers/api/test/area-model.test.ts` (round-trip, write-behind, alarm, delete) and the runtime integration test now checks that `area_model` rows exist and lose the install on delete.

## 2026-11-14 area-cells task 11: scenario tests
- `workers/api/test/area-scenarios.test.ts`, against the pure reducer: 8, 2 and 1 phones (CELL for the dense cell, COARSE and unpublished for the sparse ones); a 30-phone outage confirming at CELL precision with one CONFIRMED and one RESTORED push; three sparse cells that link after 3 co-outages and then confirm in the group at LINKED precision; a border cell whose CONFIRMED notice raises a POSSIBLE in the neighbor parent (NEIGHBOR), re-evaluating only the scopes touching the notice cell.
- The first scenario found a gap: a sparse cell's own CELL engine opened a POSSIBLE outage and `cellStatus` showed it at CELL precision. Open outages now record `shownFor`, the cells whose selected scope was that scope when the outage opened (design section 4), and only those cells show it.
- Miniflare is not used for these: the runtime integration test already covers the shell. `detection-engine` task 16 (simulator generators) is not done; the scenarios build their events by hand.

## 2026-11-14 web-and-area-pages tasks 1 and 7: publisher and public index
- Task 1: area-cells R2.6 added (publish to the public index). The reducer now outputs `publish` (changed views and tombstones) and remembers the last published JSON per scope; ADR 0010 has an implementation note.
- Task 7: `web/index-core.ts` (whitelist sanitizer, `applyBatch` writing only changed rows, `snapshot`), `web/index-actor.ts` (`PublicIndex` SQLite Durable Object, binding `PUBLIC_INDEX`, migration v3), `web/index-reader.ts` (null when the index fails). The area actor sends the batch and requeues it on failure.
- Tests W2 (index part) in `workers/api/test/web-index.test.ts`: no install ID or extra field survives, no view without "3+", and a scope whose members fall below 3 is removed (tombstone), driven through the real reducer.

## 2026-11-14 web-and-area-pages task 8: routes, JSON APIs, 405, sitemap, robots
- `workers/api/src/web/routes.ts`: `/`, `/area/:slug`, `/c/:cell`, `/install`, `/privacy`, `/robots.txt`, `/sitemap.xml`, `/api/v1/public/map`, `/api/v1/public/area/:slug`, `/api/v1/public/cell/:cell/outages?days=` (clamped 1 to 30). GET and HEAD only, 405 with `Allow: GET, HEAD` otherwise. Every route goes through `PageCache`; an uncached page reads the index once; an unavailable index gives pages without status (5 s cache) and APIs a 503.
- `index.ts` sends `/v1/*` to the ingest handlers and everything else to the site. Site origin and install values come from Worker vars.
- Tests W7 and route tests in `workers/api/test/web-routes.test.ts`; the runtime integration test now fetches `/robots.txt`, `/api/v1/public/map` (through the real `PublicIndex`), a 405 and a 404.

## 2026-11-14 web-and-area-pages task 9: replay builder in tools/sim
- New workspace `tools/sim` (no new external dependency: vitest, fast-check, typescript). `src/replay.ts` runs the real engine with the default parameters once per distinct event time of a fixture and writes frames (area state, events, the explanation of the newest decision). `src/fixture.ts` builds the synthetic Lagos fixture: 10 phones, one "Your spot only" drop with a YES label, 7 drops within 1.7 s, replugs over 18 s. `scripts/build-replay.mjs` writes `packages/shared/fixtures/replay.json` (26 frames: Normal, Your spot only, Possible, Confirmed, Restored).
- Honest device count: `recordedDevices` is 0 for a synthetic fixture and counts only REAL phones in a recording; `source` is SYNTHETIC.
- Tests in `tools/sim/test/replay.test.ts`: W5 (every frame equals an independent engine run on the same prefix, any phone count, jitter up to 2 s and replug spread), the committed file equals a fresh build, labels on every object, refusal of unlabeled input, DM2 default parameters. `demo-label-check --all` is clean.
- The engine ignores simulated events, so the builder strips the flag on its private copy only: ADR 0015 (PROPOSED).

## 2026-11-15 review follow-up: delete drains the outbox
- `AreaActor.deleteInstall` now calls `afterChange`, so a delete that drops a scope below 3 phones sends the public-index removal and neighbor notices at once instead of waiting for the next ingest or alarm.
- Test: `area-model.test.ts` "delete queues the public-index change" (R12.1, A8).
- `workers/api/README.md` written with the area section (area-cells task 12, partial; ADR 0006 numbers still open).
- ADRs 0014 and 0015 stay PROPOSED; listed in `docs/session-notes.md`.

## 2026-11-14 session handoff
- The unfinished detection engine is pushed to branch `wip/detection-engine`, not `main`, because 2 tests fail. `main` stays green. The handoff, how to start a new session, and every open question for the human are in `docs/session-notes.md`. `docs/status.md` is current.

## 2026-11-15 merge gates and origin/main merge on work/detection-d5
- Ran the four merge gates from `docs/session-notes.md` on the branch: `D5_settle_equivalence` passes, `detection-audit.mjs` is clean, `traceability.mjs --check` passes, and `npm test`, typecheck and Biome lint are green.
- Merged `origin/main` into `work/detection-d5`. Two doc conflicts (`docs/kiro-log.md`, `docs/status.md`) were resolved by keeping both log entries and the branch status. No code changed and no threshold, dependency or stored data changed.
- Gates were rerun on the merged tree and all pass. Output is in `/tmp/gates.log`.
- Open for the human: push the branch and merge PR #1 into `main` (a sub-agent cannot push). ADRs 0014 and 0015 are still open.

## 2026-11-15 audit blockers fixed on work/detection-d5
- `tail(k, mu)` returned 0 instead of about 1 when `k < mu` and the first term underflowed (`tail(1,800)`, `tail(3,5000)`). It now returns 1 when `k <= mu` and the first term is below 1e-300, and still returns 0 for `k > mu`. This also fixed `P1_single_unplug_never_alerts` at 2000 runs. No threshold changed. Tests: `D2_poisson_tail_accuracy large mu` in `tail.test.ts`.
- `D5_settle_equivalence` got a 120 s test timeout (2000 runs take about 16 s). Run count and assertions are unchanged.
- `design.md` section 8 now says a settled outage closes at `start + 12 h`, matching `closeAt` in `settle.ts`.
- CI `checks.yml` runs the detection suite with `FC_NUM_RUNS=2000`, as `testing.md` states.

## 2026-11-15 web-and-area-pages task 10: Judge page
- `workers/api/src/web/judge.ts`: `/judge`, `/judge-sw.js` and `/api/v1/public/judge/replay`. The banner "Simulated replay" and the title are in the server HTML. Every replay step (state, event, the engine's drops, armed phones, baseline rate, probability and thresholds in words) is server-rendered, so the page reads with scripts off. One nonce script adds play, pause, restart and 1x, 2x, 4x speed, and registers a small service worker that keeps the last `/judge` page for an offline refresh (R6.7). The service worker handles only `/judge`.
- Honest provenance line: "0 real devices recorded this outage" for the synthetic fixture, "not live" always. "Your spot only" appears on the Judge page labeled as a simulated phone, and on real pages only in the legend.
- Separation (R6.8, P9): `WebDeps.replay` is read only by the Judge routes; `/judge` never reads the public index. `index.ts` imports `packages/shared/fixtures/replay.json` (static, built by `tools/sim`). The CSP gained `worker-src 'self'`, and layout CSS gained `[hidden]` and button styles.
- Tests W6 in `workers/api/test/web-judge.test.ts`. `docs/status.md` now says detection and area-cells are merged into main. The Playwright visual check is task 11.

## 2026-11-15 cleanup and web-and-area-pages task 11 (code parts)
- detection-engine tasks 1 and 2 ticked: shared types and the ingest amendment (design section 9) exist, and `packages/detection` is scaffolded and tested. Its README was still the placeholder; it now states the contract.
- area-cells task 12 stays open: traceability A1 to A12, the kiro-log entry and the README area section are done, but ADR 0006 has no measured startup or CPU numbers.
- web-and-area-pages task 11: added test `R4 size budget` (every public HTML page under 30 KB), the visual-check list in `.kiro/steering/judge-demo.md`, and W1 traceability. The 390 x 844 visual check is NOT done: the sandbox kills `wrangler dev` when a command ends, so the Playwright browser got ERR_CONNECTION_REFUSED. Task stays unticked.
- `docs/status.md` lists ADR 0016 under "Open for the human".

## 2026-11-15 D5 fix: re-finalize baseline days when an outage closes
- CI run 43698156024 (seed -677795666) failed `D5_settle_equivalence` at 2000 runs. Cause: the sweep finalizes a day's baseline bucket at day end + W. If an outage that started that day was still open, its exposure was subtracted up to infinity. `settle()` later folds the same day from the closed outage (subtracting only to the restore time), so the settled run had about 100 s more exposure in that hour and a slightly different `lambdaPerSec`, `muValue` and `p` for later windows.
- Fix in `packages/detection/src/sweep.ts`: when an outage closes (RESTORED or EXPIRED), `refinalize` recomputes the finalized buckets of the days from its start to its end and clears the lambda cache. The property is unchanged. No threshold, param, dependency or stored data changed.
- Test: the shrunk counterexample is a fixed case in `packages/detection/test/d5-regress.test.ts`. The CI seed fails on the old code and passes now.

## 2026-11-15 field-telemetry task 1: DeviceDay schema and strict validator
- `packages/shared/src/device-day.ts`: `DeviceDay` type and `parseDeviceDay` (hand-written, no schema library). Exact keys at every level (R3.4), size cap 8 KiB (R2.3), at most 64 job and 64 receiver delay samples and 16 replug-to-ring samples, gap histogram with fixed edges `GAP_EDGES_MS` (1, 5, 15, 60, 240 min, then open-ended), `armedMs <= chargingMs`, histogram buckets sum to the gap count.
- Fixtures in `packages/shared/fixtures/telemetry/`: `device-day.json`, `device-day-station.json`, `device-day-invalid.json` (14 named rejects with codes). Tests: `packages/shared/test/device-day.test.ts` (F1 schema part, property tests with fast-check).
- The largest aggregate the caps allow is under 8 KiB, so `TOO_LARGE` is a safety net, not a reachable branch; the test pins that.
- Not done here: the Kotlin test that reads these fixtures (task 4 needs the Android aggregator first).

## 2026-11-15 field-telemetry task 2: metric functions and gate evaluation
- `packages/shared/src/field-metrics.ts`: `nearestRank` (same definition as `tools/probe/analyze/src/stats.ts`), `percentileOrHidden` (hidden below 20 samples), `armedRatio` (null below 1 h), `alarmRate`, gap histogram helpers (`gapBucket`, `addGapToHist`, `mergeHists`, `histPercentileBucket`, `bucketUpperMs`) and `evaluateGates` (armed, delay, maker, milestone, kill criterion).
- Tests F3 and F7 in `packages/shared/test/field-metrics.test.ts` (property tests plus boundary cases at exactly 90% and 60 s).
- Reading of the spec, to confirm: the delay gate pools `delayJobMs` and `delayReceiverMs` (time until the Sensor noticed the plug-in); replug-to-ring is reported but is not gated. The maker gate accepts Tecno or Infinix only (R10.1), unlike the probe gate, which the human widened to Samsung. Armed gates use normal-mode days only (R4.5); a day with more than 26 h of charging is ignored as suspect. No threshold changed.

## 2026-11-15 field-telemetry task 3: outage classes, OUTAGE_RECORD and MISS
- `packages/shared/src/field-outage.ts`: `OutageRecordOut`, `MissRecordOut`, `classifyOutage` (design section 5 table) and `countLabels` ("No" wins over "Yes", as `labelFor` in the engine).
- `workers/api/src/area/field.ts` and the reducer: `AreaOutput.fieldRecords` carries `OUTAGE_RECORD` (counts only, an opaque 16-hex key, no install ID, no cell, no scope key) and `MISS` (unplug time and armed count in its cell). The model outbox collects them; nothing consumes them until the telemetry actor (task 5).
- Found while testing: a "No" label makes an unplug human in the engine, so an all-"No" outage leaves the engine and its record would never show the false alarm. Fix: a reported outage that its evaluated engine no longer holds is emitted once with `withdrawn: true` and fresh label counts; an outage the engine re-dates within one window keeps its record key and earliest start. Only the scope shown for a cell with a drop reports an outage, so a cell outage is not counted again by its parent.
- A "Yes" label waits one detection window (`missPending`, and `nextAlarm` wakes the actor) before it can be a miss; an unplug that also has a "No" label is not a miss.
- Tests F4 in `packages/shared/test/field-outage.test.ts` and `workers/api/test/area-field.test.ts`.

## 2026-11-15 detection-engine task 17: evaluation benchmark
- `packages/detection/bench/evaluate-bench.mjs` (`npm run bench -w packages/detection`) times one `evaluate()` with one new event on a stored state for 100, 500 and 5,000 live events, at 30 phones and at 10 events per phone. Kept out of `npm test`. No new dependency.
- Confirmed with the Cloudflare docs: Workers Free gives 10 ms CPU per request; a Durable Object has the same per-invocation limit as the Worker plan, so we plan for 10 ms.
- Result on the sandbox VM (Xeon 8259CL, Node 22): 500 events p95 3.7 ms, inside the 5 ms target, so no D1 follow-up task. 5,000 events take 14 ms (30 phones) to 179 ms (500 phones), over budget. Numbers and method are in the ADR 0005 addendum.

## 2026-11-15 detection-engine task 16: 30-phone outage generator
- `tools/sim/src/fixture.ts`: `outage30Fixture(jitterMs)` builds a 30-phone outage in the existing fixture format (ADR 0015) with `syntheticFixture`. Every event and label carries `simulated: true`.
- Contract test `tools/sim/test/outage30.test.ts`: over random jitter (0 to 2 s), the replay shows CONFIRMED no later than 10 s after the last UNPLUG. The engine is called through `buildReplay`; no detection logic in `tools/sim`, no params change.
- The `demo-label-check` hook script and its two hooks in `file-checks.json` already existed (with tests in `hooks.test.mjs`). Nothing was added or loosened; `node .kiro/scripts/demo-label-check.mjs --all` passes.

## 2026-11-15 field-telemetry tasks 1 to 3: human answers applied, main merged in
- Merged origin/main (PRs #4, #6, #7) into `work/field-telemetry-1-3`; conflicts only in `docs/status.md`, `docs/kiro-log.md` and `docs/session-notes.md`, both sides kept.
- The human answered "yes to all": `GATE_OEM_MAKERS` in `packages/shared/src/field-metrics.ts` now accepts Tecno, Infinix or Samsung (as ADR 0013), the F7 test checks Samsung passes and Pixel does not, and field-telemetry R10.1 says so. Design section 4 now lists `key` and `withdrawn` on `OUTAGE_RECORD`. Gap edges, `fieldSent` and `missPending` are approved; no code change.
- Still open: the miss armed count is per cell, R5.5 says per scope.

## 2026-11-15 demo-mode task 2: fixture sanitizer and forbidden-shape scanner
- `tools/sim/src/sanitize.ts`: `sanitize(raw)` turns a raw recording (install IDs, epoch times, res-8 cells) into the shared fixture format: aliases `A1`, `A2` by first event, times as offsets from the first event, cells as the res-7 parent. It refuses an empty recording, an invalid cell or time, a label for an unknown install, and a recording across two res-7 parents (the fixture format has one area). `scanForbidden(value)` walks keys and values and reports install IDs, res-8 cells, ISO dates, epoch-millisecond numbers and coordinate shapes. `sanitize` runs the scanner on its own output and throws if anything is found.
- Test DM6 in `tools/sim/test/sanitize.test.ts` (property tests with fast-check, scanner positive and negative cases, a sanitized recording through the real engine). Raw test events are built through a typed helper, because they are real events and the `demo-label-check` heuristic is for simulated factories; no allow marker was added.
- Assumption: the scanner covers the shapes in R6.3 and the design (install ID, absolute date, res-8 cell) plus epoch times and coordinates. Email and phone-number shapes are not scanned: the `privacy-guard` hook blocks those words in code, and the fixture schema has no field that could hold them. No hook was edited or bypassed.
- Recorded events get `simulated: true` in the fixture (ADR 0015: the replay is a simulation of the recording); the phones keep role `REAL` so the replay still states the real device count.

## 2026-11-15 demo-mode task 3: ScenarioGenerator, demoPlan and the unplug track
- `tools/sim/src/scenario.ts`: `ScenarioGenerator(seed)` (seeded mulberry32; jitter 0 to 2,000 ms, replug spread 0 to 20,000 ms), `demoPlan(params)`, `trackFromScenario`, `buildUnplugTrack` and `buildDemoReplay`. `demoPlan` searches armed counts from 10 and drop counts upward for the smallest drop count that the real engine confirms at the worst timing (every neighbor drops 2 s late, replugs 20 s late), with the judge's single drop showing no alert, then adds a margin of 2 drops. It returns `reachable: false` with a reason when no plan fits up to 30 armed phones; `buildUnplugTrack` then throws, so no file ships.
- Result with `DEFAULT_PARAMS`: 10 armed (9 simulated neighbors), the engine needs 5 drops, the plan uses 7 (6 neighbors plus the judge), the same numbers as the requirements decision. Seed 20261114 confirms 478 ms after the unplug and restores 3,065 ms after the replug.
- `replay.json` now has `unplugTrack`: frames as offsets from the judge's unplug (phase UNPLUG) or replug (phase REPLUG), each with the engine state and explanation, plus `engineParams` (the exact parameters the engine ran with, for DM2). The judge's own drop is a `judgeEvent` marker on the frame, not a simulated event, so every event listed in the file is `simulated: true` (DM5). `npm run build:replay -w tools/sim` regenerates the file; the replay part is byte-identical to before.
- Tests in `tools/sim/test/scenario.test.ts`: DM2 (params recorded and equal to `DEFAULT_PARAMS`, frames equal the engine run on the same prefix, a changed parameter set changes the plan), DM4 (any seed, any jitter and spread, margin, not reachable, plan follows params), DM5 (one judge drop, all file drops simulated, committed file). The W5 test now compares the replay part of the committed file only.
- No engine logic in `tools/sim`, no parameter or threshold change, no new dependency. `FC_NUM_RUNS=2000` passes for the new tests; the existing `R17_outage30` test times out at its 5 s limit at 2,000 runs (not changed here).

## 2026-11-15 fix(ingest): integration test waited for the first usage report only [spec:event-ingest task:8]
- CI run 43712336912 failed once in `workers/api/test/integration.test.ts` (`stats.counters['result.duplicate']` was undefined); the same code passed before and after.
- Cause: a test-timing race, not an ingest bug. Each area actor reports usage to the registry on its own flush alarm. The test polled `/v1/stats` until `rowsWritten > 0`. If an alarm fired between the first POST and the resend (slow CI runner), the first report held `type.UNPLUG` but not the duplicates, the loop stopped, and the assertion read a partial total. No requirement is violated: R7 and R11.4 only promise that counters are reported, not when.
- Fix: the poll now waits until `rowsWritten`, `type.UNPLUG` and `result.duplicate` (at least 3) are all present. The assertions are unchanged; no retry, skip or weaker check.

## 2026-11-15 fix(probe): immediate reschedule, not OS backoff; record first Samsung run [spec:feasibility-probe]
- Branch `work/probe-immediate-reschedule`. The human ran the feasibility probe (everyday mode, `docs/probe-checklist.md`) on one Samsung and sent the export.
- Saved the export byte-for-byte as `docs/probe/2026-11-15-samsung-a.json` (alias, maker, SDK and battery/plug facts only; no personal data). Verified the orchestrator's hand analysis with `tools/probe/analyze`; where they differ, the library's numbers are used (M2/M6 pair 0 plug-ins/unplugs, because the two job starts came ~28 min and ~17 min after plug-in, past the 10-minute pairing window). Result note: `docs/probe/2026-11-15-samsung-a.md`.
- Findings: armed time **17.7%** over 9.43 h charging (gate INCOMPLETE because <12 h, but well under the 90% bar and the 50% kill line); all 10 job stops `STOP_REASON_TIMEOUT` after ~600 s; restart gaps doubled (~50, 61, 142, 241, 515, 986, 1963, 3989 s). A bad run is a valid run and stays recorded.
- Cause: `ProbeJobService.onStopJob` returned `true`, which reschedules via the job's default 30 s exponential backoff (Context7-confirmed Android reference; `retry = stopTime + 30000 * 2^(n-1)`). That is the doubling. It contradicts ADR 0001.
- Fix (task 2): `onStopJob` returns `false` and the probe schedules a fresh job itself (no OS backoff). The decision is isolated in a pure `RestartPolicy` object with a JVM unit test (`R1_...`). Stop and next-start logging is unchanged, so M5 gaps stay measurable.
- Fix (task 3): the M8 expedited-with-charging test keeps trying the combination (its purpose, per the spec) but is now recorded as a known, documented limitation (`known=true`, doc URL in the comment); it never crashes the app. Expedited jobs allow only network, storage-not-low and persistence constraints (Context7-confirmed), so this answers ADR 0001 alternative 2: not viable.
- Updated ADR 0001 with the measured facts (addendum only; no threshold or decision change). No tester step in `docs/probe-checklist.md` changed (the fix is internal; the Install step already points at the newest release).
- Bumped the probe app to `versionCode 2`, `versionName 0.0.2`. Release tag for the orchestrator to push: `probe-v0.0.2` (the `android` workflow publishes the signed debug APK for `probe-v*`).
- Verified on the JVM/Node, not on a phone: the analyze numbers and the restart decision. NOT verified: that the fix raises armed time on the Samsung. The human installs the new APK and reruns; feasibility-probe task 8 stays unticked.
- Checks: `tools/probe/android` `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` BUILD SUCCESSFUL (10 unit tests pass: 7 ProbeContractTest + 3 RestartPolicyTest). `tools/probe/analyze` `npm test` 14 pass. No TypeScript changed.

## 2026-11-15 docs(steering): record blanket human approval, accept open ADRs [spec:none task:governance]
- Branch `work/human-blanket-approval`. The human said to stop asking for permission and decide. Recorded in `docs/session-notes.md` under Decisions.
- Steering (`definition-of-done`, `tech`, `privacy`, `release`, `docs-servers`): the "ask the human" steps now say blanket approval was given on 2026-11-15; agents decide and record the choice in an ADR. Every privacy rule is unchanged. `product.md` claims discipline is unchanged. No hook script was edited.
- ADRs 0005, 0007, 0008, 0009, 0011, 0014, 0015, 0016 marked ACCEPTED (2026-11-15). ADR 0009 routing: option 1 as its Decision recommends. ADR 0013 stays PROPOSED until the probe Result exists.
- Spec amendments that follow from the decisions: area-cells R11.4 (one re-hint pass, ADR 0014) and the public-rule note; field-telemetry R5.5 (miss armed count per cell).
- All open questions in `docs/session-notes.md` resolved and moved to Decisions. `docs/status.md` now lists only human-only items.

## 2026-11-15 feat(shared): pairing code, shard routing and attempts rule [spec:home-watch task:2]
- Branch `work/home-watch-2-4`. New `packages/shared/src/pairing.ts`: 30-symbol alphabet (no 0, 1, I, L, O, U), 10-symbol code, rejection-sampled generator, `shardFromHash`, pair ids that carry their shard, pure `decideClaim` (one successful claim, 10-minute life, burn after 5 failures, every failure the same), and strict request parsers. `parseDeleteRequest` now accepts an optional `pairIds` list (viewer side of delete-my-data).
- Decision (ADR 0009 refinement): option 1 stays, but the shard comes from the station's install id, not its parent cell, because a parent hash cannot be turned back into an actor name and moves would orphan rows. Offers and pairs live in a `PairingActor` per shard (task 4). Known gap recorded: five stations per viewer is app-side only.
- Tests: `H5_pairing_rules` in `packages/shared/test/pairing.test.ts` (properties: alphabet and shard of any generated code, at most one match, none after expiry, burn after five failures). The Worker part of H5 follows in task 4.

## 2026-11-15 feat(api): pairing offer, claim and remove endpoints [spec:home-watch task:4]
- Branch `work/home-watch-2-4`. New `PairingActor` per shard (binding `PAIRING`, migration `v4`), `PairingCore` (sync, store port, in-memory in tests), `SqlPairStore`, `hashPairingCode`. Routes `POST /v1/pair/offer`, `/v1/pair/claim`, `/v1/pair/remove`; `POST /v1/delete` now also clears pairs and offers (station by its own shard, viewer by the listed `pairIds`).
- Security: the stored value is an HMAC-SHA-256 of the code under `INSTALL_TOKEN_SECRET`, compared in constant time; every failed claim returns the same 404 body and headers (unknown key, wrong secret, bad shape, used, burned, expired); 5 failures burn the offer; offers and claims use the ingest token bucket per install (429 with `retry-after`); one live offer per station; 5 viewers per station checked at offer and claim. The claim returns only `pairId`, no cell.
- Stored-data change is the one ADR 0009 accepted; column list and the two accepted gaps (5 stations per viewer is app-side; the station cell for tasks 5 to 7 is added later) are in the ADR refinement.
- Tests: `H5_pairing_rules`, `R1.10 remove a pair` and `H8_delete_removes_pairs` in `workers/api/test/pairing.test.ts` (including a property over random link sets that nothing is left for a deleted install). Platform APIs used are already used elsewhere in the Worker (Durable Object SQLite, alarms, Web Crypto HMAC); their doc URLs are in the code comments. No new Cloudflare API, so no new docs lookup was needed.
- Runtime check: `integration.test.ts` now runs the pairing actor and `SqlPairStore` in the local Workers runtime (offer, wrong claim, claim, remove, station delete), so the SQLite store is exercised, not just typechecked.

## 2026-11-15 feat(app): ingest Uploader with a fake transport [spec:event-ingest task:6]
- Branch `work/ingest-6-powerlog-3` (worktree). Built the Kotlin Uploader in `apps/android/app/src/main/kotlin/app/outage/net/`: `Wire.kt` (strict wire model mirroring `packages/shared/src/ingest.ts`), `WireJson.kt` (encode/decode reusing the hand-written `MiniJson`, no new dependency), `Outbox.kt` (`OutboxPort`, `Transport` fun-interface with `TransportResult`, `CredentialsProvider`, `ElapsedClock`, `PendingEvent`), and `Uploader.kt` (policy, batching, back-off, ack).
- The transport is behind `Transport` with a fake in tests (design section 9). The sensor is NOT built here (task 10 adapts the real `SensorEvent` to `PendingEvent` and supplies the real transport, after `sensor-android` task 9). `PendingEvent` is the Outbox-to-Uploader contract type so the uploader does not depend on the unbuilt sensor.
- Policy implemented (R9): detection events and LABEL send immediately; state-only batches wait up to `stateMaxWaitMs` (15 min) measured by the oldest event's age; events go in seq order, batched to `maxBatchEvents` (100); `elapsedMs` is stamped once per batch at send time using one `elapsedRealtime()` (R9.6); only accepted, duplicate and permanent-rejection results are acked, via a cumulative longest-handled-prefix ack; transient results and failed requests keep events; simulated and LOST events are never sent and are acked locally in seq order (R9.7); failed requests back off with full jitter under a cap (R9.4).
- Tests (JUnit 4, seeded random): `UploaderTest` covers I7 (convergence under random whole-request and per-event transient failures over 200 seeds with a stateful idempotent fake server; exactly-once storage; seq-order within each request; contiguous-prefix resend), plus R9.1/R9.2 timing, R9.6 re-stamp, R9.4 jittered cap, and R9.7 exclusion. `WireContractTest` reads the shared fixtures in `packages/shared/fixtures/ingest/` (R1.4) and asserts decode, round-trip, and that only strict-schema keys are emitted (no wall-clock field).
- Verified on the JVM only (unit tests); no device or real network involved. Checks: `:app:testDebugUnitTest` for `app.outage.net.*` 14 tests pass; `:app:lintDebug` and `:app:assembleDebug` BUILD SUCCESSFUL.

## 2026-11-15 feat(power-log): NERC tariff band config, validator and promise copy [spec:power-log task:3]
- Branch `work/ingest-6-powerlog-3` (worktree). Added `apps/android/app/src/main/assets/bands.json` (bands A-E with promised minimum hours, per-band sources, a checked date and a provenance note; a top-level checked date and official-source list), the pure-Kotlin `BandConfig` parser/validator and `BandStrings` key list in `app.outage.log`, and the supply-promise copy strings in `res/values/strings.xml`.
- Band hours were looked up from NERC (nerc.gov.ng) via web search. Only Band C's 12-hour floor is confirmable from readable NERC text (the 2021 public notice and 2020 press release say bands D and E are served less than 12 h/day), so only Band C is `verified: true`. Bands A, B, D, E are `verified: false` with sources and notes; Band A carries NERC's April 2024 Band A order as its official source but the 20-hour figure is only in news reports. Decision recorded in ADR 0020. No figure is invented; the human confirms the rest against the NERC MYTO order PDFs before release (power-log design section 2).
- `BandConfig.parse` throws on a bad shape; `BandConfig.validate()` returns content problems (hours 0..24, https sources, valid dates, a verified band must cite an https nerc.gov.ng source, unique ids, non-blank name/note). Copy strings are labelled an estimate and never use refund, compensation or claim (R5.4, PL6).
- Tests (JUnit 4): `BandConfigTest` reads the shipped asset, validates it, checks the five bands and their verification status, exercises the validator's negative cases, and checks the band copy strings via `StringPackCheck` (present, well-formed, no forbidden words, estimate label).
- Verified on the JVM only. Checks: `:app:testDebugUnitTest` 93 tests pass (0 failures), `:app:lintDebug` and `:app:assembleDebug` BUILD SUCCESSFUL; `bands.json` is packaged in the debug APK.
## 2026-11-15 test(web): 390 px visual check, fix page defects [spec:web-and-area-pages task:11]
- Branch `work/web-11-area-12`. Added `workers/api/visual/check.mjs` and `run.sh` (Playwright, headless Chromium, 390 x 844; `wrangler dev` started and stopped inside one shell command because this sandbox kills background servers). ADR 0019 records the `playwright` devDependency; it is in `.kiro/approved-dependencies.json`. New `visual` job in `.github/workflows/checks.yml`.
- First run found defects, fixed in `workers/api/src/web/layout.ts`: state chips (14.4 px) and `.note` text (15.2 px) are now 16 px; header and footer links were 20 to 22 px tall and are now 44 px.
- Also found: the steering example cell `/c/8f2830828052d25` is not a valid res 8 cell (404); steering and script use `88589c9861fffff`. `/area/yaba` renders the 404 page because no catalog area has `checkedBy` yet (R10.3). That is expected and needs a human check of the area centres.
- Passing after the fix: no horizontal scroll (scrollWidth 390) on `/`, `/judge`, `/area/yaba`, `/c/...`, `/install`, `/privacy`; text >= 16 px; tap targets >= 44 px (inline links inside sentences exempt); no console errors; only same-origin requests; judge controls (play, pause, restart, 1x 2x 4x) fit and work; `/judge` offline reload shows the banner via the service worker and Cache Storage holds only `/judge` (ADR 0016 now verified in a browser); scripts-off `/judge` shows the banner and all five state labels. Screenshots in `docs/visual/`.
- Not verified: the deployed domain, a real iPhone, and an area page with data (no area is listed yet).

## 2026-11-15 docs(area): measured startup and CPU for the area actor, ADR 0006 addendum [spec:area-cells task:12]
- Branch `work/web-11-area-12`. Added `workers/api/bench/area-bench.mjs` (`npm run bench -w workers/api`; needs `--experimental-transform-types` because `area-model.ts` uses parameter properties). It runs the real AreaCore, AreaModel, SQL stores and engine on `node:sqlite` behind a `SqlStorage` shim, with 3, 10, 30 and 100 phones per cell.
- Measured (Xeon Platinum 8488C, Node 22.23.4, local, not workerd): startup 0.32 / 0.57 / 1.19 / 3.57 ms median; alarm 2.9 to 5.3 ms; ingest of one UNPLUG 2.4 / 2.5 / 4.5 / 17.7 ms; 20-event batch 5.2 / 4.2 / 6.1 / 19.8 ms. First `neighborsOf` (loads h3-js) 42 to 118 ms, once per isolate.
- Finding: against the free-plan 10 ms CPU limit, a parent with 70 phones fits (cold call 9.4 ms p95); 210 phones on a cold actor does not (12.9 ms), and 700 phones does not even warm (ingest ~18 to 20 ms). About two thirds of the time is the detection engine's drop processing. No threshold, schema or scope rule was changed. Options (cap live events, split hot parents per res-8 cell, Workers Paid) are listed in the ADR 0006 addendum and each needs its own ADR if chosen.
- Not verified: real workerd CPU (the clock does not advance in synchronous code; read the dashboard after deploy) and whether module load of h3-js counts as request CPU.
- Task 12 ticked. Traceability A1 to A12 and the README area section were already done.

## 2026-11-15 feat(field): Worker telemetry endpoints and actor [spec:field-telemetry task:5]
- `POST /v1/telemetry` (install token, revoked installs refused, strict `parseDeviceDay`, day must be within the 90-day retention and at most one day ahead, 6 uploads per install per hour in isolate memory, last upload wins, an identical repeat writes no row). `GET /v1/admin/field/:day` with `FIELD_READ_TOKEN` (digest comparison, 401 for missing or wrong, 500 when unset, day checked after the token).
- `TelemetryActor` (SQLite, migration v4): `device_day`, `outage_record` (replace by opaque key), `miss_record`, 90-day prune alarm. Area actors now send `fieldRecords` to it after each change; a failed send is requeued (`AreaModel.requeueFieldRecords`). Delete-my-data removes the install's device-days in the same call that clears the area rows.
- `packages/shared/src/field-dump.ts`: `FieldDump` type and `assignAliases` (sorted install IDs to `D1..`). Silent devices (seen in the last 7 days, absent on the day) are returned so the report can raise `UPLOAD_GAP`.
- Decisions: outages are listed by the UTC day they started, misses by the unplug day; a miss is keyed by (time, armed count), so two misses in the same millisecond with the same count merge; the rate limit is per isolate, so it is lenient after a restart (same as the register limit). No new dependency; the stored data is the data ADR 0011 lists.
- Tests: `workers/api/test/telemetry.test.ts` (F2 server part as a property, F8 as a property over random installs, auth, rate limit, day bounds, delete, dump contents, prune) and `telemetry-integration.test.ts` (real Workers runtime: upload, admin read, delete; six phones confirm an outage and the record reaches the telemetry actor with no install ID or cell).

## 2026-11-15 feat(field): report generator in tools/field [spec:field-telemetry task:6]
- New workspace `tools/field` (`@outage/field`, no new dependency). `buildDay` is a pure function: the admin JSON, `failures.json` and the existing spec folders in, the Markdown, the new spec files and the new index out. Layout follows `references/report-template.md`; gates come from `evaluateGates` and percentiles from `nearestRank` and `percentileOrHidden` in `packages/shared`, so there is one copy of each formula.
- Reuse, not rewrite: Bugfix Spec skeletons and dedup come from `planBugfix` in `.kiro/skills/field-report/scripts/new-bugfix.mjs`; every generated report is checked with `checkReport` from `check-report.mjs`. Added `new-bugfix.d.mts` and `check-report.d.mts` next to the scripts so TypeScript can import them; the scripts are unchanged.
- `bin/field-report.mjs`: fetch (token from the environment, https or localhost only), `--input` for offline runs, `--dry-run`. Writes the report, specs and `failures.json` only after the checker passes. Fetch failure writes the one-line note and files nothing; a corrupt `failures.json` writes a note and stops.
- Decisions are in ADR 0017 (ARMED_CRITICAL versus ARMED_LOW, outage signatures as `other:unknown:normal`, UPLOAD_GAP at two missing days, gap reasons printed only if safe, byte-identical rerun, fixture candidates by drop count). `device-day.ts` lost its constructor parameter properties so Node's strip-only mode can run it; `isSuspectDay` and `dayMode` now accept any object with the field they read.
- Tests (39): F5 (property over random dumps: checker clean, no ID-shaped text, same output twice), F6 (new signature gives exactly one spec, known signature none, same day twice gives the same report, property over day sequences), signature boundaries, strict input, CLI (files, rerun, dry run, fetch failure, no token in output, corrupt index), golden `rich.md` and `empty.md`.

## 2026-11-15 feat(field): schedule record, /field-test procedure, dry run [spec:field-telemetry task:7]
- Read the Kiro Web docs (https://kiro.dev/docs/web/automations.md, `.../sandbox/environment-variables.md`, `.../sandbox/internet-access.md`). Findings: a scheduled task runs a prompt (up to 10,000 characters) in autonomous mode on daily, hourly or cron schedules in UTC; secrets and variables are available as environment variables in the sandbox; the result is a pull request, never a push to `main`. R7.3 amended and ADR 0018 written. The question "can the schedule hold a secret" is answered yes.
- `.kiro/schedules/field-test.md`: name `outage-field-test`, daily 06:00 UTC (`cron(0 6 * * ? *)`), the prompt text to paste (2,400 characters), the secret `FIELD_READ_TOKEN` and variable `WORKER_URL`, the network allow-list (`registry.npmjs.org` and the Worker host), and eight human setup steps with the exact `wrangler secret put FIELD_READ_TOKEN` command.
- `.kiro/steering/field-test.md` now holds the exact commands (generate, check, commit) instead of the manual list; `SKILL.md` steps 1 to 3 use the CLI. The CLI's default repo is the repository the script is in, so it works from any directory.
- Dry run: `tools/field/test/recorded/2026-11-15-samsung-probe.json` is the real Samsung probe day in the admin-answer shape (numbers from `docs/probe/2026-11-15-samsung-a.md`; only measured fields filled). `tools/field/test/schedule.test.mjs` starts the real command as a child process, checks the report against `golden/recorded-samsung.md`, runs `check-report.mjs`, reruns the day (no change, no second spec), and covers the fetch-failure and missing-variable paths with no token in any output. The report for that day: gate not met, armed 0.18 with the exemption on, `ARMED_CRITICAL:samsung:15:normal` filed, kill criterion triggered (one phone, 9.4 h, so thin data).
- Still for the human: deploy the Worker, set the secret, create the schedule (steps in the schedule record). Task 8 (first real run) waits for those and for the phone aggregator (task 4).
- Side effect: the `/field-test` steering grew, and the `sensor-engineer` agent test (resources under 85,000 characters) failed at 87,161. The steering was cut to 1,690 characters and `docs/adr/0004-station-mode-plug-observation.md` was removed from that agent's resources (its prompt already states the ADR's decision; the file is still in the repo). Total now under the limit; no test was changed.

## 2026-11-15 chore(merge): merge origin/main into work/ingest-6-powerlog-3 [spec:power-log task:3]
- Merged origin/main; kept both sides of the log and notes conflicts. Tariff band ADR 0017 renumbered to 0019; event-ingest task 6 and power-log task 3 ticked. Bands A, B, D and E stay unverified.
## 2026-11-15 chore(merge): merge origin/main into work/web-11-area-12 [spec:web-and-area-pages task:11]
- Merged origin/main; kept both sides of the log and notes conflicts. Playwright ADR 0017 renumbered to 0019 (docs/adr/0019-playwright-visual-check.md) because main already has 0017-field-report-rules; the spec-lint test requires contiguous ADR numbers, so 0020 failed.
- Open for the human: both branches now use ADR 0019 for different ADRs; the second to merge must renumber to 0020.

## 2026-11-15 chore(merge): merge origin/main into work/home-watch-2-4, record review findings [spec:home-watch task:4]
- Merged origin/main. Code conflicts resolved by keeping both sides (handlers, index, helpers, shared index, wrangler). Telemetry took migration `v4` on main, so `PairingActor` moved to `v5` (workers/api/README.md updated).
- ADR 0009 now lists the PR 13 security review findings: per-offer cap is the real control, the limiter is per shard actor and in memory, viewer cleanup depends on the phone's pair list (station remove is the fallback), dead viewers keep a seat, failed-claim timing, offer-retry token spend (not a one-line fix, left). Home-watch task 8 notes the UI must list pairs with remove.
- `docs/status.md` updated. `npm test`, lint, typecheck and traceability check pass.
- Open for the human: `docs/status.md` cites ADR 0020 (tariff bands), which exists only once PR 15 merges.

- Tariff band ADR renumbered again to 0020 after merging main (main has 0019-playwright-visual-check).

## 2026-11-15 chore(merge): merge origin/main (PR 15) into work/home-watch-2-4 [spec:none task:merge]
- Merged origin/main after PR 15 landed. Only `docs/kiro-log.md` conflicted (two places); kept both sides. `docs/status.md` already lists event-ingest 6 and power-log 3 (ADR 0020). ADRs 0017 to 0020 are contiguous.
- Checks: `npm test` (150 hook and skill tests plus all workspace suites), lint (4 warnings, not checked against the base), typecheck and `traceability.mjs --check` all exit 0. Not pushed.

## 2026-11-15 fix(power-log): verify tariff band hours from NERC orders [spec:power-log task:3]
- Read the three NERC PDFs in bands.json with pypdf: the 2021 notice (1 page) and 2020 press release only confirm the 12-hour boundary; the 2024 Band A addendum lists feeders and has no hours. Found the minimums on NERC's HTML FAQ (https://nerc.gov.ng/faq/electricity-tariffs/): A 20, B 16, C 12, D 8, E 4. Marked all five verified in bands.json, updated BandConfigTest and ADR 0020.

## 2026-11-15 ci(deploy): Cloudflare Worker deploy workflow and guide [spec:event-ingest task:11]
- Added `.github/workflows/deploy-worker.yml`: skips with a notice when the Cloudflare secrets are missing, runs lint, typecheck, tests and spec-lint, deploys with the pinned wrangler, creates `INSTALL_TOKEN_SECRET` only when missing (never printed), pushes `FIELD_READ_TOKEN` when its GitHub secret exists, then smoke checks `/` and `/api/v1/public/judge/replay`. Permissions are `contents: read`. Doc URLs are in the workflow comments.
- `workers/api/wrangler.jsonc` already has migrations v1 to v5 (all SQLite classes), so it is unchanged.
- Added `docs/deploy.md` (click path in plain English), a pointer in `workers/api/README.md`, and ADR 0021.
- Found: workers.dev applies Browser Integrity Check, so the smoke check sends a descriptive User-Agent. The Worker reads `APK_SHA256`, not `APK_SHA`.
- Open for the human: add the secrets listed in `docs/deploy.md`. Firebase is not used by this workflow. CI files go through a PR, not straight to main.

## 2026-11-15 docs(map): spec and ADRs for the in-app outage map and Insights [spec:app-map-insights task:none]
- The app must be the full experience, so Area becomes a real map and a new Insights screen carries the charts. Wrote `.kiro/specs/app-map-insights/` (requirements, design, tasks), ADR 0022 (custom Canvas hex map, no basemap, no tile server) and ADR 0023 (custom Canvas charts, Vico compared and rejected). No new Gradle dependency, so `approved-dependencies.json` is unchanged.
- Amended `app-shell` requirements: Area is a map, bottom bar gains Insights.
- Open: the Worker route `/api/map.json` and its fixture are task 1 of the new spec. API facts for gestures, Canvas and bottom sheets are marked unverified until task 2 checks them with Context7.

## 2026-11-15 feat(map): pure map geometry, parser, insights calc and demo data [spec:app-map-insights task:2,4]
- Added `app.outage.map` (model with the 3-phone floor, `AreaMapParser`, projection, hex grid hit test, pan and zoom transform with clamps, `DemoAreaMap`) and `app.outage.insights` (`InsightsCalc`, `PromiseText`, `DemoOutages`). No Android imports, no new dependency (ADR 0022, ADR 0023). 124 JVM tests pass, covering AM1 to AM4 and IN1 to IN6.
- Parser tests use an inline JSON string because no shared map fixture exists yet. Demo hexes are generated without H3; ids start with `sim-`.
- Open for the human: task 1 (Worker `/api/map.json` and shared fixture) must land so Kotlin tests can read the shared file. Lint was not run. Compose screens, gesture API checks with Context7 and the tap sheet are tasks 3 and 5 to 11.

## 2026-11-15 feat(app): Area map, Insights screen and 5-tab bar [spec:app-map-insights task:3,5,6,7,8,9,10,11]
- Area is now a hex map drawn on a Compose Canvas: dark theme, a pattern per state (solid, hatch, dots, outline) next to the colour, pulsing rings on confirmed hexes, pan, pinch, double tap, zoom buttons, animated recentre, collapsible legend, area name labels that drop when they overlap, a list view, an offline banner, and a bottom sheet per hex (state, since, restored, 3+ phones wording, 30 day history, Follow this area). Insights has a Light Score ring, outage tiles, bars with the band promise line, a weekday by hour heatmap, the worst-slot sentence, longest outages, a 12-week line and the promise card. Charts are custom Canvas in `ui/charts/` and draw in with animation. Early state (under 7 days) and empty state follow R10.
- Bottom bar: Home, Area, Insights, Log, Settings. `Route.Insights`, deep link `insights`, strings in English and Pidgin. Added `AreaMapSource` (demo, Worker JSON, file cache), `InsightsSource`, `CellStyle`, `LabelPlacer`. Both screens default to demo sources and show the Simulated chip. The Worker source switches on with `-PoutageApiBase=https://...` at build time.
- Checks: `assembleDebug`, `testDebugUnitTest` (all pass) and `lintDebug` exit 0. No new Gradle dependency.
- New stored data: the followed area slug (ADR 0024). Delete-my-data clears it and the map cache.
- Open: Worker route `/api/map.json` (task 1) does not exist yet. No emulator here, so there are no screenshots and the TalkBack pass (task 12) is still to do. Compose and Material APIs were checked by compiling, not by a docs server, which was not reachable in this run. Insights has no Power Log timeline to read yet.

## 2026-11-15 fix(map): review fixes, Worker map route, INTERNET permission, real Insights source [spec:app-map-insights task:1,5,6]
- Review issues 1 to 3: added `GET /api/map.json` (`workers/api/src/web/map-json.ts`, route in `web/routes.ts`), shared type `packages/shared/src/map.ts` and fixture `packages/shared/fixtures/map/map.json`, the `INTERNET` permission, and `PowerLogInsightsSource` plus `InsightsSources.choose`. With the Worker address set Insights shows an empty state, never simulated data. Task 6 is unticked (no Power Log timeline yet), task 1 is ticked. ADR 0025.
- Issue 4: Vitest `M1_floor` (example and fast-check property) fails if an uncovered cell carries a state, a time or history, or if the JSON has any count key. Issue 5 not changed: no count field exists and the cache is app-private (ADR 0025 alternative 1). Issue 6: design now says the demo map is hard-coded; task 12 stays open.
- Checks: workers/api vitest 253 pass, tsc exit 0, biome clean on the new files (the rest of `workers/api` already had biome findings before this change, left alone). Gradle `assembleDebug testDebugUnitTest lintDebug` exit 0, 4 new JUnit tests pass.
- Open: set `-PoutageApiBase` in the release build once the Worker is deployed; the Power Log timeline replaces `PowerLogTimeline.None`.

## 2026-11-15 docs(map): spec-lint sections and IN2 to IN5 traceability [spec:app-map-insights task:none]
- Added the gap analysis (requirements), sequence diagram, data model note and testing strategy (design), dependency graph (tasks), a README index row, and separate traceability rows IN1 to IN6 naming the real JUnit tests. All six have tests. Docs only.

## 2026-11-21 fix(live): map from the full catalog, live API default, post-deploy check [spec:web-and-area-pages task:5]
- `/area/yaba` 404 cause: every entry in `catalog.source.json` has an empty `checkedBy`, so `LISTED_AREAS` is empty by design (W7, R10.3). `/api/map.json` was empty for the same reason: it used the listed areas. The city key `lagos` was right. Fix: `WebDeps.mapAreas` (all catalog areas) feeds only `/api/map.json`, so cells show as NO_DATA (ADR 0025). Area pages and the sitemap stay gated. I did not fill `checkedBy`: it is a person's check of each centre.
- `gradle.properties` defaults `outageApiBase` to the live Worker (ADR 0024 updated); `-PoutageApiBase=` gives demo. `wrangler.jsonc` vars SITE_ORIGIN and APK_URL (releases page).
- Task 5: curl against the live URL passed (cache-control, nonce equals body nonce and changes per response, nosniff); the same check is a deploy-worker.yml step.

## 2026-11-22 docs(ux): one information architecture and design system for app and web [spec:ux-redesign task:1]
- The human could not tell what the website was. New spec `ux-redesign` (requirements, design, tasks) fixes the shape: app first run is one screen and one button, Home is a map plus feed, the dock has Home, Insights and Settings (Area merges into Home, Log into Insights). Web is a landing page at `/`, a real-data replica at `/app`, and a labelled simulation at `/app/simulate`; `/judge` will redirect there.
- ADR 0026 (information architecture), ADR 0027 (web, vanilla JS, size budget: 30 KB stays for static pages, app pages get 100 KB, strict CSP), ADR 0028 (design tokens shared by Compose and CSS). Updated `judge-demo.md` (checks and 390 x 844 plus 1280 x 800 screenshots) and `product.md`.
- Docs only, no code. Next: task 2 tokens, task 3 landing.

## 2026-11-22 feat(web): landing page and web app replica [spec:ux-redesign task:3]
- `/` is now a landing page (pitch, hex picture, three steps, Open web app, Watch a blackout, Install on Android). `/app`, `/app/insights`, `/app/settings` replicate the phone app: hex map as the hero from `/api/map.json` (server drawn, redrawn by `/app.js`), tap an area to zoom and see its state, feed, honest empty state "No phones reporting here yet", dock at the bottom on a phone and as a left rail at 1280 px. One stylesheet `/app.css` (`design.ts`, tokens from ADR 0028 kept inline until task 2).
- The old text home page moved to `/areas`. `/app/simulate` and `/judge` both serve the existing replay page for now (alias, relabelled "simulation"); the real simulation player is task 5. CSP gets `'self'` next to the nonce for script and style so the two same-origin files load. Size budget test: 30 KB for static pages, 100 KB for the app with script and CSS (ADR 0027).
- Visual check extended to 1280 x 800 and the app flow (hex tap zooms, dock moves). Screenshots in `docs/visual/`. Dock labels are 14 px (the check allows 14 px inside the dock only).

## 2026-11-22 feat(web): simulation player and polish [spec:ux-redesign task:5]
- `/app/simulate` is now the real player (`simulate.ts`, `/simulate.js`): one sentence, one button, phones drop in one hexagon, tracker Power on / Possible / Confirmed / Restored with counts, "How sure is Outage?" numbers, sticky banner "Simulated, not live data". Driven by `/api/v1/public/judge/replay`. `/judge` is a 301. Service worker caches only the four simulation paths (ADR 0029).
- Polish: `/app` map labels are larger and nudged apart, the empty card is shorter with two side-by-side buttons, landing buttons fit on one row at 1280 px. `.btn` font shorthand was invalid on `button` (13 px text); fixed.
- Tests: `web-judge.test.ts` rewritten (banner, 301, one button, SW paths, W6). Visual check plays the simulation at both sizes and checks offline reload. Screenshots in `docs/visual/` (`simulate-*.png`).

## 2026-11-22 feat(android): one-step first run, Home map and feed, three-tab dock [spec:ux-redesign task:6,7]
- First run is one screen with one button (`FirstRunScreen`, asks for notifications on API 33+), backed by `OnboardingFlow.firstRun`. Home is the hex map on top with the feed below and setup cards for battery and area. Dock is Home, Insights, Settings; `Route.Area` and `Route.Log` are gone, old links map to Home and Insights. Empty map says "No phones reporting here yet".
- `ui/Tokens.kt` (ADR 0028 values, hand kept in step with `design.ts`), `Theme.kt` and `MapPalette.kt` use it; cell patterns follow the ADR. ADR 0030 records this.
- Tests: RoutingTest updated, two new UX8 first-run tests, onboarding invariant allows the finished first-run record. Phone never runs detection. `assembleDebug`, `testDebugUnitTest`, `lintDebug` pass. No Compose screenshots (new dependency, no emulator), left to the Kiro IDE pass.

## 2026-11-22 fix(ci): post-deploy check accepts same-origin scripts [spec:ux-redesign]
- The `deploy-worker` run for the PR #20 merge failed at "Post-deploy header check" with "/ body nonce differs from CSP nonce": the landing page has no inline element, only `<script src="/app.js">`, so no `nonce="…"` was in the body.
- The check moved to `.github/scripts/post-deploy-check.sh`. Every `<script>` or `<style>` must carry the CSP nonce unless it is a same-origin `src="/…"`; stylesheets must be same-origin; the `__OUTAGE_NONCE__` placeholder must not appear; the nonce must change per request. Pages: `/`, `/app`, `/app/simulate`, `/install` (`/judge` is now a 301 with `no-store`, so its target is checked instead).
- `.kiro/scripts/test/post-deploy-check.test.mjs` runs it against a stub server: passes on nonce-carrying inline plus same-origin, fails on an inline script or style without the nonce, a wrong nonce, the placeholder, an external or protocol-relative script, and a repeated nonce. Run against the live URL: exit 0.

## 2026-11-22 refactor(api): one folder per job, and a file map [ADR 0031]
- `workers/api/src`: `ingest/`, `area/`, `pairing/`, `registry/`, `telemetry/`, `public-index/`, `web/{landing,app,simulate,area-pages,site,catalog}`. `judge.ts` is `simulate/replay.ts`, `map.ts` is `area-pages/map-svg.ts`, `registry.ts` is `registry/revocation.ts`, `web-judge.test.ts` is `web-replay.test.ts`. URLs, class names and migrations unchanged; `wrangler deploy --dry-run` bundles.
- `ARCHITECTURE.md` lists every tracked file with its job; `architecture.test.mjs` keeps it in step with git. Steering `structure.md` points to it. A committed `.pyc` is removed.
- The map polish (basemap) is paused at the human's request and stashed, not committed.

## 2026-11-22 docs(probe): second Samsung run analysis and sensor decision [spec:feasibility-probe task:8]
- Saved the human's second probe export (`docs/probe/2026-11-15-samsung-b.json`, alias `samsung-b`, Samsung SDK 35, probe v0.0.2; row 5 `known:true` confirms the build) byte for byte, and wrote the note `docs/probe/2026-11-15-samsung-b.md` from `tools/probe/analyze`. Verified numbers: armed **73.6%** over **8.28 h** charging (up from 17.7% over 9.43 h in run 1); restart gaps p50 29 ms / p95 239 ms / max 11.1 s (the OS backoff is gone); stops TIMEOUT 29, DEVICE_STATE 2, CONSTRAINT_CHARGING 4; 5 of 5 armed-unplugs seen by the job in 0.3 to 6.5 s; but 0 of 19 plug-ins armed a job within 10 min, the four that armed took ~26/~23/~22/~32 min, and a ~20-replug burst armed nothing. Gate still INCOMPLETE (no 12 h condition), 90% not met, 50% kill line not triggered.
- Decision (ADR 0001 addendum + ADR 0004 addendum): the immediate-reschedule fix worked but is not enough; the job's ~22 to ~32-minute arming delay after plug-in is the dominant loss. Receiver-driven arming (ADR 0004 mechanism, already proven by the reference foreground-service logger: every plug change within ~1 s) is promoted to the **primary** observer; the Job driver stays as a backup. This is a real-app design decision for the `sensor-android` and `station-mode` specs; **no probe v0.0.3** is built (the receiver path is already demonstrated; the one unmeasured variant, a normal-mode static manifest receiver, needs a shared analyze-contract change outside this agent's scope and is handed off as a future probe). Android APIs verified via Context7 with doc URLs in the ADRs (power-broadcast manifest exemption, deferrable charging-constraint job, expedited-job constraints, specialUse foreground service).
- feasibility-probe task 8 stays unticked (gate not met). `ARCHITECTURE.md` lists the two new files; the file-map test passes. No code changed; `tools/probe/analyze` run only to read numbers.
- 2026-11-16 docs(adr): trimmed ADR 0001 probe addenda to key facts, detail lives in docs/probe (feasibility-probe task 8); fixes agents resource-limit test.

## 2026-11-23 feat(alerts): PushPlanner and quiet window [spec:alerts-and-light-alarm task:6]
- `workers/api/src/alerts/`: `quiet.ts` (window test, minutes of day plus UTC offset), `strings.ts` (English push text, wide-area wording for COARSE), `planner.ts` (pure `plan`: drops decisions older than 10 minutes and non-public cells, skips kinds not followed and already sent or queued, picks `alerts` or `alerts-quiet`, checks the 4 KiB limit). Messages carry no token.
- Tests L5, L6, L12 in `workers/api/test/alerts-planner.test.ts`. LABEL (task 1) was already in main, so no shared type change was needed.

## 2026-11-23 feat(alerts): FCM v1 client and send loop [spec:alerts-and-light-alarm task:7]
- `workers/api/src/alerts/fcm.ts`: `FcmClient` with injected `fetch`. Builds an RS256 JWT through Web Crypto from the `FCM_SERVICE_ACCOUNT` secret, exchanges it at the Google OAuth endpoint, caches the access token until a minute before expiry, refreshes once after a 401. One message per request with high priority, 600 s ttl and the channel id. Maps UNREGISTERED, QUOTA_EXCEEDED (Retry-After honoured), UNAVAILABLE/INTERNAL/failed request to retry, anything else to drop. Missing or malformed secret gives a drop, never an error that holds the value.
- `workers/api/src/alerts/sender.ts`: `runSends` sends at most 40 messages per invocation, drops messages older than 10 minutes, removes a subscription on UNREGISTERED, and on a retryable error backs off (1 min doubling, cap 1 h) and holds the rest of the batch.
- Test L8 in `workers/api/test/alerts-fcm.test.ts` (JWT signature verified with a key generated at run time).
- Docs checked: FCM error codes, FCM v1 message fields, Google service-account OAuth, Cloudflare Web Crypto. URLs are in the file header comment.

## 2026-11-23 feat(alerts): subscriptions, follow endpoints, push hook, delete [spec:alerts-and-light-alarm task:5]
- `packages/shared/src/follow.ts`: strict `parseFollowRequest` and `parseUnfollowRequest` (no extra fields, token pattern, window 0..1439 or both null, offset within 14 h).
- `workers/api/src/alerts/`: `store.ts` (SQLite `subscription`, `push_queue`, `push_sent`), `core.ts` (follow, unfollow, `onPushes`, delete, prune), `hook.ts` (public precision per pushed cell, so pushes only go for cells with a public status). `AreaActor` gained `follow`, `unfollow`, the push hook in `send()`, queue dispatch (40 per invocation), the queue time in its alarm, and deletion in `deleteInstall`.
- `workers/api/src/ingest/handlers.ts`: `POST /v1/follow` and `/v1/unfollow` with install token, revocation check and a per-install limit. `FCM_SERVICE_ACCOUNT` added to `Env`.
- `.github/workflows/deploy-worker.yml` pushes `FCM_SERVICE_ACCOUNT` as a Wrangler secret when the GitHub secret is set (piped, not printed); `docs/deploy.md` explains it. ADR 0035 records the storage and sending decisions.
- Test L7 in `alerts-server.test.ts` (UNREGISTERED removal, delete-my-data, one row per install and cell, endpoints) and `alerts-sql.test.ts` (the real SQL text on SQLite).
- Note: `npm test` showed a different `post-deploy-check` node test failing on each run in this sandbox when run with the whole suite; they pass alone and on main. The TypeScript suites all pass.
## 2026-11-23 docs: feasibility gate waived, receiver-primary sensor [spec:sensor-android task:0, spec:station-mode task:0]
- The human waived the feasibility gate (no more probe runs, no Tecno or Infinix test). ADR 0013 now records the waiver, both Samsung runs' numbers and the residual risk. Feasibility-probe tasks 8 to 10 are closed by waiver. `docs/status.md` updated.
- New ADR 0032: the foreground-service receiver is the primary sensor for everyone, the job is the backup. `sensor-android` and `station-mode` requirements, design and tasks carry an amendment note and a new order. Shared schema and privacy rules unchanged.

## 2026-11-23 feat(sensor): receiver-primary sensor, job backup, real upload [spec:sensor-android tasks:1-11, spec:station-mode tasks:2-7, spec:event-ingest task:10] [ADR 0033]
- Built on the human's order with no device test. `packages/shared/src/sensor.ts` adds `SensorEvent`, `SensorTelemetry`, `Diagnostics` and a strict check, with `fixtures/sensor/sensor-events.json` read by Vitest and JUnit.
- Kotlin pure core in `apps/android/.../sensor/`: plug classification, the stop decision table, and one state machine fed by both drivers (receiver primary, job backup). Dedupe by state gives one UNPLUG and one REPLUG per drop for any interleaving (seeded loops, T1/T4). Telemetry and diagnostics come from the event log. Controller tests run against fake adapters.
- Android: SQLite outbox with a persisted seq counter, `SensorService` (specialUse foreground service, power receivers, 10-min heartbeat, START_STICKY, onTimeout), `ChargingJobService` (record first, reschedule without OS back-off), `BootReceiver`, manifest entries. The sensor starts after first run and on app resume.
- `net/HttpApi.kt`, `SensorOutbox.kt`, `UploadDriver.kt`: register on first upload, POST events to `BuildConfig.API_BASE`, server delete. `source` stays local until the wire schema adds it (ADR 0033).
- 32 new JVM tests, all Android tests, lint and assembleDebug pass. Docs: ADR 0033, traceability, ARCHITECTURE.md.


## FEAT-003 onboarding, battery and sensor switch (sensor-android task 12, station-mode task 8, event-ingest task 11)
- First run already started the sensor (afa2008). Added Settings "Power sensor" switch and "Battery setup" screen (oem-guide.json steps plus the exemption prompt), `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- Docs: android and Worker READMEs, probe-checklist Station section, ARCHITECTURE.md. Station-mode task 1 deferred in ADR 0034. Load run needs a person.
- Only `assembleDebug` was run, by instruction.

## fix(sensor): string pack and agent resource limits [spec:sensor-android task:12]
- `StringPackTest` AS7 (app-shell R7) failed on the battery step line `Text("${i + 1}. $s")`. Moved to string resource `battery_step_item`.
- `agents.test.mjs` limit (85,000 characters of file:// resources) failed for `sensor-engineer`. Dropped ADR 0001 and sensor-android `tasks.md` from its resources. No test changed.
- Full checks now exit 0: Gradle testDebugUnitTest, lint and assembleDebug; npm test, lint and typecheck; spec-lint; architecture test. This replaces the "only assembleDebug" note above.

## 2026-11-23 chore(merge): merge origin/main into work/alerts-server [spec:alerts-and-light-alarm task:merge]
- Conflicts were in `ARCHITECTURE.md` (ADR range row) and `docs/kiro-log.md`; both sides kept. Main already had ADR 0032 (receiver-primary sensor), so the push subscriptions ADR was renumbered to `docs/adr/0035-push-subscriptions-and-sending.md` and its one log reference updated. The ADR range row now reads 0001 to 0035.
- `npm test`, lint, typecheck, spec-lint and the architecture test pass. `npm test` failed once in four runs with the output lost; the likely cause is the known flaky `post-deploy-check` test (unconfirmed).
- Open: confirm which test flaked.

## 2026-11-23 feat(home): battery heartbeat [spec:home-watch task:1]
- Station on battery now sends `DISARMED` with reason `HEARTBEAT_ON_BATTERY` every heartbeat interval (state machine phases `Dropped` and `NotCharging`; state unchanged). `TelemetryCalc` ignores it, so it is no gap and ends no interval.
- Worker: `AreaCore` treats it as proof of life only: seq window and last-seen, no armed change, nothing handed to the engine. `reason` travels to the area actor for this one value. Shared constant `HEARTBEAT_ON_BATTERY`, wire fixture `event-heartbeat-battery.json`, sensor fixture now has 5 events.
- Station-mode R5.5 and T6 text amended. No `source` on the wire (still deferred, ADR 0034).

## 2026-11-23 feat(home): HomeState and station event window [spec:home-watch task:3] [ADR 0044]
- `packages/shared/src/home.ts`: `foldPower`, `homeState` (OFFLINE after 30 minutes of silence, with the last known state) and `mergeWindow` (power events only, deduplicated, at most 500, older ones folded into a seed event). Ties sort UNPLUG last; a repeated UNPLUG keeps the first since.
- H1 to H4 in `packages/shared/test/home.test.ts` (fast-check): silence never gives OFF, any order, duplication and batching give one state, non-power events and heartbeats change nothing, extra area input changes nothing.
- ADR 0044 records where the state lives (the pairing shard actor, not the area actor) and the stored-data additions for tasks 5 to 7.

## 2026-11-23 feat(home): station state in the shard, alarm multiplexer, home push, viewer API [spec:home-watch tasks:5,6,7] [ADR 0044]
- Built on the human's order; only the tasks' own tests, typecheck and lint were run. No device or field test.
- `workers/api/src/home/`: `HomeCore` (state per paired station from `foldPower`, last-seen written at most every 10 minutes, silence to OFFLINE at 30 minutes, push retry, daily prune of sent memory and 7-day-dead tokens), `planner.ts` (texts "Home: power off since 2:14 p.m.", age rule, sent memory by pair, version and kind, quiet channel, OFFLINE normal priority), `wake.ts` (`planAlarm`: set only when the alarm would sit more than a minute late), `forward.ts` and `cache.ts`.
- The state lives in the `PairingActor` of the station's shard, not the area actor (ADR 0044). The area actor keeps a watch list (install and shard, no cell) filled when a claim succeeds, and forwards a watched station's accepted events once per batch. The offer may carry the station cell (`POST /v1/pair/offer`), used once to find the area actor and never stored on a pair.
- `GET /v1/home/:pairId` (token plus `X-Install-Id`, viewer only, one 404 for everything else, 10 s cache per pair and viewer). `FcmOutgoing` gained optional `priority`.
- Schema: `pair_offer.station_cell`, `pair.push_failed_ms`, tables `station_state` and `pair_sent`, `home_watch` in the area actor. Older shards get the columns by `ALTER TABLE`.
- Tests: `home-watch.test.ts` (H6, H7 as properties, viewer API, H8 state parts), `home-sql.test.ts` (real SQLite), shared tests for the response shape and the offer cell.
- Known gaps: a station that moves to another res-7 parent is not forwarded until it pairs again; `since` after pairing is the first heartbeat heard. Compose screens (task 8) still need `cell` in the offer request.


## 2026-11-23 feat(home): app screens and ViewModels [spec:home-watch task:8] [ADR 0045]
- Built on the human's order; only the task's own checks ran (Gradle testDebugUnitTest, lint, assembleDebug; Vitest for the Worker files touched; typecheck). No device test.
- App: `app/outage/home/` (`HomeApi`, `HomeView`, `HomeWording`, `HomeWatchModel`, `PrefsPairBook`) and `ui/HomeWatchScreens.kt` (viewer screen, station pairing screen, Home card, `HomeWatchViewModel`). Code entry only, no QR. Wording "Home: power on since 2:14 p.m.", "Station offline" with "Last known: ...", age shown on a stale cache.
- Worker: `POST /v1/pair/list` for the station's pair list (ids and creation times) and the no-push token `none`, skipped by the home push planner, until Firebase Messaging exists (ADR 0045).
- Delete-my-data on a viewer now sends its pair ids.
- Tests: `HomeWatchTest` (12, reads `packages/shared/fixtures/home/home-response.json`), three new cases in `workers/api/test/home-watch.test.ts`.

## 2026-11-23 test(home): router-down scenario, checklist, traceability [spec:home-watch task:9]
- `tools/sim/src/home-scenario.ts` builds a station's deliveries (heartbeats, a power cut with the router down, buffered upload at reconnect in any order) and reads the viewer's answer through the shared `homeState` and `mergeWindow`. Every event has `simulated: true`.
- `tools/sim/test/home-scenario.test.ts`: silence shows ON then "Station offline" with last known ON, never OFF; after reconnect OFF since the real cut, or ON since the real return; a fast-check property over cut time, outage length, router delay and upload order.
- `docs/probe-checklist.md` has a Home Watch section. Traceability lists H1 to H8 plus the scenario and the open latency row.
- Task 9 stays unticked: the device push latency check is left for the human and needs Firebase Messaging in the app (ADR 0045). The human asked for no device testing now.

## 2026-11-23 feat(sensor): plug observer and demo flag [spec:demo-mode task:1]
- `sensor-android` amended with R13 and a design note: `PlugObserver` (a code-registered `ACTION_BATTERY_CHANGED` receiver that reports only plug changes, no Job, no Outbox) and `DemoFlag` (in-process, suppresses the "Power just went?" prompt while a demo is open, cleared on leave or after 30 s in the background).
- The prompt itself is not built in this branch; whoever builds it must check `DemoFlag.suppressPrompt(now)` before showing it.
- Tests: `PlugObserverTest` (3). Gradle testDebugUnitTest and lint clean.

## 2026-11-23 feat(demo): DemoSession and the replay loader [spec:demo-mode task:4]
- `app/outage/demo/ReplayFile.kt` reads `replay.json` and refuses the file if the file, a phone, a frame, an event, a neighbor or a track frame lacks `simulated: true` (DM1). `DemoSession` plays the unplug track at the judge's unplug plus each frame's offset on an injected clock, shows the judge's dot (real, or simulated in simulate mode), the engine's state and explanation from the file, and a demo alarm flag after Restored. No engine on the phone.
- `tools/sim` replay frames' events now carry `simulated: true` too, so DM1 holds for every event; `replay.json` was rebuilt with `npm run build:replay -w tools/sim` (decisions unchanged).
- DM3 is a source-import check of the demo package (only its own package, `MiniJson` and Kotlin), not a store diff: the package cannot reach any real store.
- Tests: `DemoSessionTest` (6), `DemoArchitectureTest` (1).

## 2026-11-23 feat(demo): replay player and screen [spec:demo-mode task:5]
- `ReplayPlayer` plays the recorded replay frames on an injected clock with play, pause, restart and 1x, 2x, 4x. Gaps are squeezed with the web player's rule (ADR 0029), so a run takes about 15 s and both players feel the same.
- `DemoReplayScreen` shows the banner "Simulated replay", how the outage was recorded (synthetic for now), the step tracker, one dot per simulated neighbor, the count, the "Your spot only" legend and the engine's numbers from the file.
- `app/build.gradle.kts` copies `packages/shared/fixtures/replay.json` into generated assets (`CopyReplay`), the same file the Worker imports, so there is one copy in git. DM7 app side checks both paths and the built asset's hash.
- Tests: `ReplayPlayerTest` (4).

## 2026-11-23 feat(demo): Judge mode screens [spec:demo-mode task:6] [ADR 0046]
- Built on the human's order; only the task's own checks ran (Gradle testDebugUnitTest, lint, assembleDebug). No device run (task 7 stays open).
- `JudgeFlow` (pure) and `ui/DemoScreens.kt` (`DemoViewModel`, `JudgeScreen`): Judge home with Watch a recorded outage, Unplug my phone, How it works and Leave; the Unplug page with the plug observer, "Plug in your charger first", "Unplug your charger", the demo prompt, the explanation from the file, labelled simulate buttons and the demo alarm. A banner on every page. Leaving discards the session; `DemoFlag` is set while open.
- Entry: "Try Judge mode" on the first-run screen (no consent needed, dock hidden) and a Settings row. One shell route `feature:judge` (ADR 0046).
- The demo alarm is a stand-in (default alarm sound for 5 s and on-screen "Demo" text) until the Light Alarm path from `alerts-and-light-alarm` is merged (ADR 0046).
- Tests: `JudgeFlowTest` (5).

## 2026-11-23 feat(tokens): one token source for web and app [spec:ux-redesign task:2]
- `packages/shared/design/tokens.json` is the source. `tools/tokens/build.mjs` writes `tokens.css`, `workers/api/src/web/app/tokens.gen.ts` (used by `design.ts`) and `ui/Tokens.kt`. `--check` finds stale files. The Kotlin output matches the old hand file, plus the two Light values (`accent`, `noData`) it lacked.
- Test UX3 in `.kiro/scripts/test/tokens.test.mjs`. Built on the human's order; only the generator and UX3 were run, not the full suite.

## 2026-11-23 feat(detection): golden fixture harness [spec:detection-engine task:18]
- `test/golden.test.ts` replays every `fixtures/*.json` and compares decisions. The folder has no fixtures until the field test records one. README and traceability updated. Task 15 (Kiro IDE pass) left open.

## 2026-11-23 fix(detection): golden test without node types [spec:detection-engine task:18]
- `test/golden.test.ts` now loads fixtures with `import.meta.glob` (`vite/client` reference) instead of `node:fs`, `node:path` and `import.meta.dirname`, so `npm run typecheck` passes without `@types/node` (no new dependency, `src` stays I/O-free).
- Ran on the human's order: typecheck, biome on the file, Gradle assembleDebug. Not run: npm test, full lint, spec-lint, architecture test, Android unit tests and lint. The fixtures folder is empty, so the glob path is unexercised. Open: run the full suite once the human allows it.

## 2026-11-16 fix(home-watch): review v1 follow-up [spec:home-watch]
- Viewer delete keeps pair ids on disk until the server delete succeeds (`OutageApp.kt`). `HomeCore.view` falls back to the pair's `createdMs` so a never-heard station becomes OFFLINE. Issues 2 (forward once), 4 and 5 accepted and recorded in ADR 0036.
- Built on the human's order: no tests added or run. Only typecheck was run (see commit report).

## 2026-11-23 feat(log): REPORT events [spec:power-log task:1]
- Added the `REPORT` wire event (kind `OUT`) to the shared types and strict validator, the Kotlin wire, a contract fixture, the ingest handoff and the area reducer. The reducer keeps reports for 10 minutes and feeds the distinct-install count to the manual hint (ADR 0042).
- `npm test`, typecheck and lint were run before the commit; no new test was written for it (human asked for no more tests).

## 2026-11-23 feat(log): local log storage [spec:power-log task:2]
- Second SQLite database `outage_log.db` on `SQLiteOpenHelper` with a step-by-step migration function, `raw_input` and `setting` tables, and a memory twin (ADR 0043). Intervals and day stats are rebuilt, not stored.
- Gradle unit tests, lint and assembleDebug pass. No new test (human asked for no more tests).

## 2026-11-23 feat(log): TimelineBuilder [spec:power-log task:4]
- Pure Kotlin rebuild of the timeline from raw inputs: sensor segments, "Yes"/"No" answers, area outages (only for unanswered unplugs), manual "Power is out" and "Power is back", ends at the earliest evidence, `UNSURE` for a REPLUG end after 12 h or a sensor stop. Duplicates and arrival order do not change the result by construction.
- Not done: tests PL1, PL2, PL3 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(log): area outage sync [spec:power-log task:5]
- The Worker endpoint already existed: `GET /api/v1/public/cell/:cell/outages?days=30` in `workers/api/src/web/routes.ts`, with tests in `workers/api/test/web-routes.test.ts` that include the empty result for a cell with no public scope. No new Worker folder was added, so the design's `/v1/public/...` path is served as `/api/v1/public/...`.
- Phone side: `AreaOutageSync` fetches with `MapHttp`, parses with `MiniJson`, caches the body in a file and replaces the cached `AREA_OUTAGE` inputs. Offline it uses the cache. Only the cell is sent.
- Gradle unit tests, lint and assembleDebug pass. No new phone test (human asked for no more tests).

## 2026-11-23 feat(log): Stats [spec:power-log task:6]
- Pure Kotlin daily stats (local midnight, 23 or 25 hour days handled), month list, Light Score (null below 7 qualifying days), promise comparison (null with no band) and its estimate text, which checks it never uses refund, compensation or claim.
- Not done: tests PL4, PL5, PL6 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(freezer): Freezer Guard [spec:power-log task:7]
- Pure rules (`FreezerRules`: plan, alert once per interval, quiet hours, 1 to 24 h), settings in the log database, `FreezerGuard.sync()` over the rebuilt timeline, `AlarmManager` alarms on the monotonic clock (inexact by default, exact only when the user asks and `canScheduleExactAlarms()` allows), receiver and notification on their own channels, settings screen. ADR 0038 records `SCHEDULE_EXACT_ALARM` over `USE_EXACT_ALARM`. Device checks added to `docs/probe-checklist.md`.
- Not done: test PL7 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(insights): real Power Log in Insights [spec:app-map-insights task:6]
- `LogStoreTimeline` turns the rebuilt `OUT` intervals into Insights outages. `InsightsSources.choose(apiBase, band, timeline)`: with a Worker address the user always sees their own record or the empty state; a demo build shows the real record once it has data and the labelled demo before that. The demo now covers 12 weeks (84 days), so the 12-week trend has data. The chosen band (not a fixed Band A) feeds the promise check. ADR 0039.
- One existing assertion changed with the spec: the demo test now expects 84 days instead of 60. No test added or deleted.

## 2026-11-23 feat(log): Power Log screen, taps and sensor wiring [spec:power-log task:8]
- `PowerLogScreen` and `PowerLogViewModel`: power now, today, 30 days (bar chart), outage list with the open outage, month Light Score ring, band picker with the promise check worded as an estimate, "Power is out" (one per 10 minutes) and "Power is back", text share. `PowerLogService` and `PowerLogModel` hold the logic without Android types. Home has a card that opens it.
- The sensor's events now reach the log (`Sensor.onCreated` hook plus a read of the pending Outbox), and "Power is out" queues a `REPORT` in the Outbox (`EventType.REPORT`, `recordReport()`). ADR 0039.
- Not done: tests PL8, PL9 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(log): image share card [spec:power-log task:9]
- Decided and recorded in ADR 0040: a Canvas bitmap drawn on the phone, written to the cache and shared through `FileProvider` and `ACTION_SEND` with the text as a fallback. The card takes `ShareFacts` only, which has no location, area, install ID or name.
- Not done: test PL9 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(log): delete-my-data and traceability for the Power Log [spec:power-log task:10]
- `power_log` delete function: clears the log database and its settings, cancels the Freezer Guard alarm, clears the cached area outages and the cached share picture. It runs with the other phone-side deletes in `DeleteRegistry`; the server half still goes through the existing `/v1/delete`, which also removes the install's `REPORT` events (ADR 0042).
- `docs/traceability.md`: PL1 to PL9 rows say what is code-done and that the tests were not written, because the human asked for no more tests on 2026-11-23.

## 2026-11-23 feat(field): phone telemetry aggregator and daily uploader [spec:field-telemetry task:4]
- `DeviceDays.build` makes one `DeviceDay` for a local day from the sensor's events and diagnostics, in the exact shape of `packages/shared/fixtures/telemetry/device-day.json`. `TelemetryDriver` sends the previous day once, only with consent, a registered install and a Worker address. `IngestApi.postTelemetry` calls the existing `POST /v1/telemetry`. Consent is the interface `TelemetryConsent` over the preference `telemetry_prefs/share_diagnostics`; the Settings row "Share anonymous diagnostics" is wired to it. ADR 0041.
- Note for the onboarding agent: call `PrefsTelemetryConsent(context).set(optIn)` from the diagnostics choice. Settings registers the feature `diagnostics`; if onboarding registers its own, keep one.
- Not done: Kotlin tests F1 and F2 (human asked for no more tests). Gradle unit tests, lint and assembleDebug pass.

## 2026-11-23 feat(alarm): LABEL on the phone, AlarmPolicy, self-test mode [spec:alerts-and-light-alarm tasks:1,3, spec:onboarding tasks:1,2]
- LABEL was already in the shared types, the strict ingest schema and the fixtures. The phone side was missing: `EventDraft`, `SensorEvent` and the SQLite event table (schema v2, `ref_seq`, `answer`) now carry `refSeq` and `answer`, `queueLabel` appends one, and `SensorOutbox` sends a LABEL with only the fields the strict schema allows.
- `AlarmPolicy` (pure) and `WakeStore` with an in-memory fake. Tests L1, L2 (against a reference model), L4, L9, L10 as seeded loops, no new dependency.
- Self-test: `beginSelfTest`, `endSelfTest`, `plugChanged`, `PlugWatcher`, and `Diagnostics.selfTest`. While a test runs the controller records and appends nothing, so no listener, prompt or alarm sees it (O6). `endSelfTest` puts the machine back in line with the plug silently. The battery checklist field is left to onboarding task 7.

## 2026-11-23 feat(alarm): Light Alarm adapters [spec:alerts-and-light-alarm task:4]
- Kotlin adapters in `alarm`: `PromptNotifier` (channel `power-check`, immutable pending intents to an explicit non-exported `NotificationActionReceiver`), SQLite `WakeStore`, `ChannelSetup` and `ChannelSpecs`, `LightAlarm` (looped alarm-usage audio with a bundled fallback sound, vibration, alarm-category notification with Stop, full-screen intent only where `canUseFullScreenIntent()` allows, a wake lock capped at 120 s), `AlarmCore` and `AlarmHost`. The sensor controller notifies `AlarmCore` in-process, so the ring needs no network.
- Label writes go through a single-thread executor, so the sensor lock and the alarm lock are never taken in opposite orders. The receiver flushes the executor before it finishes.
- Manifest: `WAKE_LOCK`, `VIBRATE`, `USE_FULL_SCREEN_INTENT`, the receiver. Delete-my-data clears the wake store. Station mode shows no prompt because it has no per-unplug question flow yet; the station flag is not wired (station-mode owns it).
- Tests L3 (import scan plus a run with only store, clock and effects) and L11. Device checks stay in `docs/probe-checklist.md` and are not run (human's order).

## 2026-11-23 feat(app): alarm screens, follow, spot, permissions, charger test, Firebase Messaging [spec:alerts-and-light-alarm tasks:8,9 spec:onboarding tasks:5,6,7]
- Firebase Messaging added under the blanket approval (FCM is free on Spark, checked on firebase.google.com/pricing and the client doc). ADR 0036. BoM 35.2.0, plugin `com.google.gms.google-services` 4.6.0. The plugin is applied only when the Firebase config file exists in `apps/android/app/`, so the build works without it; `PushHost.isAvailable()` turns push off at run time. `docs/deploy.md` section 6 gives the exact file place and the CI secret `FIREBASE_CONFIG_B64` decoded in `android.yml`. `approved-dependencies.json` updated.
- ADR 0037: coarse location, asked once on the Spot screen, resolved against the published map outlines (no H3 library on the phone). The sensor manifest test still bans fine and background location; only the coarse entry left its ban list. This amends one assertion, no test was deleted.
- Screens (Compose): Light Alarm settings with Test Light Alarm (rings after 5 s, nothing sent) and the Alarm check list, Notifications permission screen, Your spot (location once or map pick with tap-able hex grid, postcode optional) with follow switches and quiet hours below, Charger test with three results. All reachable from Settings and the Home cards, so first run stays one button (ADR 0030). Permissions are asked in context.
- Tests: `FollowTest`, `SpotAndChecksTest` (O2, first-result-wins, mock confirm, Alarm check data), `tools/sim/test/push-plan.test.ts` (simulated push plan, marked simulated, no send path).
- Left: onboarding task 8 (device run, skipped by the human's order). Self-test screen has no per-step timing record and no Station offer link (no navigation handle in feature screens); the self-test text points to Settings.

## 2026-11-24 chore(merge): merge origin/main and work/power-log into work/home-watch-demo [spec:none task:merge]
- Merged `origin/main` into `work/power-log` (fed7090) and into `work/home-watch-demo`, then `work/power-log` into `work/home-watch-demo` (a3144e0), so #27 merges cleanly after #26. Kept every feature from all three branches.
- ADR numbers collided with main (0036, 0037) and between the two branches (0036 to 0038). Renumbered power-log's to 0042 and 0043 and home-watch's to 0044 to 0046, and updated references. Shaped by the ADR numbering rule that spec-lint needs contiguous numbers.
- Merge fix: two `SwitchRow` composables with the same signature; kept the one in `FreezerScreen.kt` with the `contentDescription` label. `REPORT` and the heartbeat reason are both in `ingest.ts`.
- Checks on both final trees: `npm test`, lint, typecheck, spec-lint, architecture test and Gradle unit tests, lint and assembleDebug all exit 0.
- Open: #26 has no kiro-log entry for its own merge; add one if the human wants it. No device run.

## 2026-11-24 refactor(repo): top level is android, web and core [spec:none task:layout]
- Asked for by the human: the repository should open on Android and web, with the probe beside the app and the landing page, UI and API as folders. ADR 0047 holds the old-to-new table. Entries above this one keep the old paths (`apps/android`, `workers/api`, `packages/*`, `tools/probe`).
- Moves only, with `git mv` so history follows: `apps/android` to `android/outage`, the whole probe to `android/probe`, `workers/api` to `web` (`api/`, `landing/`, `ui/app`, `ui/simulate`, `areas/`, `site/`, entry `worker.ts`), `packages/*` to `core/*`. No URL, Durable Object, migration, npm package name or Kotlin package changed.
- Updated with it: npm workspaces, `wrangler.jsonc` (`main`), the four workflows, hook matchers and scripts, agent write rules (sensor-engineer keeps to `android/outage` and the probe app, not the probe Worker), steering `fileMatchPattern` lines, all specs, skills, the Power README, `docs/traceability.md`.
- `ARCHITECTURE.md` and its test are deleted. The map is the root `README.md` and `.kiro/steering/structure.md`; `structure.test.mjs` checks that the paths they name exist.
- Shaped by: steering `structure.md` and `definition-of-done.md`, ADR 0031 (superseded in part).

## 2026-11-24 feat(design): Material 3 everywhere, new mark, the app in the browser, map-first Android [spec:material-redesign tasks:1-6]
- Asked for by the human: one modern look on every platform with the `material-3` skill (installed in `.agents/skills/material-3`, linked for Claude Code in `.claude/skills/`), a power-button mark whose stem is a charging bolt, location on first run, landing on a map, Home in the middle of the bar, and a web copy of the app for judges. ADR 0048 to 0050.
- Tokens: a full Material 3 scheme (light, dark), four state custom colours, map fills, type, shape, space; generated once with Google's colour library outside the repo, values only. CSS uses `--md-sys-*` names.
- Mark and icons: `tools/icon/build.mjs` writes the adaptive icon (with a themed layer), `ic_mark`, 30 `ic_sym_*` glyphs from `core/shared/design/icons.json`, the web logo and `/favicon.svg`.
- Web: landing with GitHub, Google Play and Aptoide buttons (the last two only when configured), `/app/simulate` rebuilt as the Android app (first run, map and sheet, replay, notification, Light Alarm, Insights, Settings), `/app` redirects, area pages on the shared stylesheet. Checked with Playwright at 390 x 844 and 1366 x 860, light and dark, the whole blackout played; no console errors.
- Android: `Theme.kt` from every token role with `LocalStatusColors`; first run Use my location or Not now (coarse, once, cell only); Home is a `BottomSheetScaffold` over a full-screen map with the spot centred; bar Insights, Home, Settings; grouped Settings. Unit tests, lint and assembleDebug pass.
- Tests: MD1 to MD8 (`tokens.test.mjs`, `icon.test.mjs`, `MaterialShellTest`, web tests updated). The old `/app` replica tests were replaced; UX8 is replaced by MD4.
- Not done: Android screenshots (no emulator in the cloud session; task 7). Bands per area on the map need area-to-band data; the user's own band shows on the spot card.
- Shaped by: steering `product.md`, `privacy.md`, `copy.md`; skill `material-3`; ADR 0037 (coarse location), ADR 0022 (no basemap).

## 2026-11-24 feat(globe): a real rotating globe, one dark design, a new mark; Material skill removed [spec:material-redesign tasks:8-10]
- Asked for by the human after rejecting the Material 3 look: "use an actual globe that rotates", "remove the Material skill", "the logo is hideous". ADR 0051.
- Removed the `material-3` skill (`.agents/`, its links in `.claude/skills` and `.kiro/skills`, `skills-lock.json`) and its mentions. Steering now says not to reinstall it.
- Globe: orthographic projection on a canvas, the same maths on the web (`web/ui/globe/globe.ts`, `/globe.js`) and Android (`map/GlobeMath.kt`, `ui/Globe.kt`). Land is 8,107 dots from Natural Earth 1:50m (public domain) in `core/shared/geo/land-dots.json`, plus the Lagos coast; `tools/geo/build.mjs` rebuilds them. It turns by itself, drags, pinches, flies down to the spot; blocks keep their state patterns; a beacon marks the city from far away.
- Design: one dark palette in `tokens.json` (no light mode), glass panels over the globe, space background on the web, first run over the turning globe on both platforms. CSS names `--c-*`, `--map-*`.
- Mark: white power ring with a yellow bolt stem on navy, flat. Four directions were drawn; D was chosen.
- Tests: GL1 to GL4 (`GlobeMathTest`), web tests for `/globe.js` and the simulated blocks, token and icon tests updated. `npm test`, lint, typecheck, spec-lint, the visual check (phone and desktop, the whole blackout, offline reload) and Android tests, lint and assembleDebug pass.
- Not done: Android screens on a device (task 7, no emulator in the cloud session).

## 2026-11-24 feat(design): Hallmark Midnight, Mona Sans, and the simulated city at real Lagos places [spec:material-redesign tasks:11-12]
- Asked for by the human: install Hallmark; use real locations ("Lekki and Yaba aren't that close"). ADR 0052.
- Installed `Nutlope/hallmark` (MIT) with `npx skills add Nutlope/hallmark --skill hallmark`. Its linter could not run here (the session refused third-party scripts); its Floor was followed by hand. Theme Midnight, Mona Sans self-hosted at `/fonts/mona-sans.woff2`, CSP `font-src 'self'`.
- Landing rebuilt in Hallmark's shape; app in the browser restyled (square, no glass, no device frame, no dot-joined labels); area pages on the same header and container; the globe without glow on both platforms.
- Demo city: 10 real areas (catalog plus Lekki from OpenStreetMap) as 174 real H3 resolution-8 blocks, one generator for web and Android. Yaba to Lekki is 11.3 km.
- Android: Midnight colours on the Material roles, square shapes, Mona Sans (wide light cut for headings). Compiles; screens not seen on a device.


## 2026-11-16 feat(redesign): Google-Maps-style app on MapLibre and OpenFreeMap, wordmark icon, Insights charts [spec:material-redesign tasks:13-14]
- Asked for by the human: "Nuke the entire website and app UI… I basically want Google Maps with translucent hex grids… useful graphs and insights… use a real map package." Choices made by the human: MapLibre + OpenFreeMap, wordmark icon, all four Insights groups, landing plus the app in the browser. ADR 0053.
- Web: MapLibre GL JS 6.16.0 vendored at build into `web/public/vendor/`, page scripts in `web/public/js/` (`map.js`, `data.js`, `charts.js`, `app.js`, `landing.js`), new `/app.css`, `/demo-city.json` route, CSP widened only on map pages. Globe, Mona Sans, `core/shared/geo` and `tools/geo` removed.
- Data: six weeks of simulated outages and a made-up tariff band per area in `demo-city.json` and `DemoCity.kt`.
- Android: MapLibre Native 13.7.1 (`OutageMap.kt`, `HexGeoJson.kt`), light theme, Insights from `AreaHistory.kt`; globe removed.
- Tests: ML1 to ML4; web 337, root 173; the visual check (phone and desktop, full blackout, Light Alarm, offline reload, 44 px targets) passes.
- Not done: Android screens on a device (task 7).


## 2026-11-16 feat(redesign): Outage Daylight, a status-first rebuild of the website and the Android app
- Asked for by the human: "Redesign the UI for both the web and mobile app. It's trash right now. I want modern... Completely nuke current UI and UX... rebuild from the ground up." Choices made by the human: clean and light, Apple-like; status first with the map one tap away; full brand freedom; every feature kept. ADR 0054, spec `docs/design/daylight.md`.
- System: new tokens (grey page, white cards, ink actions, Apple-style type scale with tracking, tile colours), Inter self-hosted on the web and bundled on Android, Lucide stroke icons for both (`tools/icon/lucide.mjs`), a new mark (a disc half solid, half ring).
- Web: four tabs Now, Map, Insights, Settings; a status hero; grouped lists with icon tiles; an area sheet on the map; charts and the map coloured from tokens; new landing; area, install, privacy and 404 pages on the same system. CSP adds `font-src 'self'`.
- Android: every Compose screen rebuilt on shared components (`ui/Daylight.kt`), the same four tabs with Now first, the share card redrawn.
- Tests: web 338, root 112, Android 251 unit tests, assembleDebug and lintDebug pass; the visual check (phone and desktop, full blackout, Light Alarm, offline reload) passes; Hallmark sloplint 0 FAIL.
- Not done: Android screens seen on a device or emulator (none available in the build container).


## 2026-11-21 chore: remove Home Watch
- Ordered by the human: remove the Home Watch feature completely. ADR 0055 supersedes ADR 0009, 0044 and 0045; `station-mode` amended (spare-phone role gone, the sensor service stays as the main sensor, ADR 0032); `home-watch` spec deleted.
- Removed: app screens, Settings items, Home card, `STATION_OFFER` onboarding step, Kotlin `home` package, Worker `api/home` and `api/pairing`, `/v1/pair/*` and `/v1/home/*`, shared `home.ts` and `pairing.ts`, fixtures, tests, the sim scenario, the `homeWatch` icon. Landing tile now Power Log.
- Data: wrangler migration `v6` deletes `PairingActor`; area actors drop `home_watch`; the app deletes its two Home Watch preference files.
- Back-compat for installed APKs: the Worker accepts and ignores `DISARMED`/`HEARTBEAT_ON_BATTERY` and a `pairIds` list on `/v1/delete`; onboarding records with unknown step names decode leniently. The phone no longer sends the battery heartbeat.
- Tests: TS 549 passing (core/shared 131, tools 59, web 275, 35, 49); Android 240 unit tests, assembleDebug and lintDebug pass.

## 2026-11-22 Kiroween submission pack
- Rewrote the top of `README.md` for judges (problem, live links, APK link, exact Judge mode path, screenshots by reference, link to the Kiro write-up). Developer sections are unchanged apart from one stale line about area pages.
- Wrote `docs/submission/`: `description.md`, `how-kiro-was-used.md`, `category.md`, `demo-video-script.md`, `judge-testing.md`, `disclosure.md`, `social-post.md`, `blog-post.md`, `human-checklist.md`.
- Counts were read from the repo, not taken from the brief: 3 custom agents (not 6), 16 specs, 16 steering files, 14 hook files holding 22 hooks, 3 skills, 1 Power. Every Kiro claim cites a path.
- Boundary data is GRID3 Operational Wards v4.0 on HDX (ADR 0056), so the pack does not call it "UN HDX".
- Shaped by: the `pitch-writer` agent rules (claims cite sources), `.kiro/steering/product.md` (no over-claiming), the Kiroween rules page.
- Gaps left for the human are listed at the end of `how-kiro-was-used.md` and in `human-checklist.md`.

## 2026-11-28 My places (ADR 0065)
- Home plus up to four more places (Work, Parents, School, Shop or a custom name of up to 24 characters), each a cell and "Ward, LGA" in `my_places`. Delete my data clears it and lists followed place cells in the server delete.
- Now: "Your places" under the Home hero, one row per place with its state from the same map source as the Map tab ("No data yet" under 3 phones), tap opens the Map on that hexagon; "Add another place?" card with one-tap chips on first visit.
- Bells follow and unfollow each place's cell with the existing follow API; failed calls retry from Now's refresh loop.
- Settings "Your spot" is now "Your places" (Home card, list, add, rename, change area, remove with Undo). Map outlines saved places with their name and lists them first in search.
- Tests: `MyPlacesTest`, `MyPlacesControllerTest`; screenshots `docs/visual/android-now-places*.png`, `android-places-*.png`, `android-place-page.png`.

## 2026-11-28 Docs and copy match Where I charge, clues, My places and the Map tab state (ADR 0063 to 0066)
- Android strings `spot_privacy`, `setup_area_body` and `place_lga_body` no longer claim the app never reads location: picking reads none; Where I charge, if on, reads it once at plug-in and keeps only the block. First-run KDoc in `ui/CommonScreens.kt` fixed the same way.
- ADR 0056 decision 5 amended by note (ADR 0063). New ADR 0066 records the Map tab keeping its camera, map and picked hex (`MapSession`, commit 0acae95).
- Specs amended 2026-11-28: `onboarding` R3.10 to R3.12, R12.4; `sensor-android` R12.3; `app-shell` R2.7, R4.4, R5.5; `app-map-insights` R1.11, R1.12, R4.5; `.kiro/specs/README.md` amendments table. Traceability rows for `CellLocatorTest`, `CluesTest`, `HereRecorderTest`, `R12_manifest_privacy_check`, `MyPlacesTest`, `MyPlacesControllerTest`, `MyPlacesScreenshotTest`, `MapSessionTest`.
- READMEs, `docs/status.md`, `docs/probe-checklist.md` and website copy checked against the code. No behaviour changed.
- Shaped by: `privacy.md` and `copy.md` steering, spec-lint, the agent resource budget test.

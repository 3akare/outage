# How we used Kiro

Plain answers to the Kiroween write-up questions. Every claim names a file you can open. Where the repo has no proof, the claim is in the "Gaps" section at the end, not here.

The whole Kiro setup is in [.kiro/](../../.kiro/). It is committed and not ignored (`.gitignore` line 36 warns never to ignore it, and the hook `.kiro/hooks/repo-guards.json` blocks it).

## 1. Kiro IDE, CLI, Web and Crew: how they differed for us

We built mostly on **Kiro Web** (app.kiro.dev), working in a cloud sandbox. The build log says so in many places. Examples: `docs/kiro-log.md` line 51 ("Not done and cannot be done in Kiro Web: Analyze Requirements and the Correctness pass"), and `.kiro/schedules/field-test.md` (a Kiro Web scheduled task).

How we handled the differences:

| Surface | What we used it for | What we found |
|---|---|---|
| Kiro Web | Almost all of the build: specs, code, tests, commits | Hooks that run on Web are only Prompt Submit, Agent Stop, Session Start, Pre Tool Use and Post Tool Use. See `.kiro/hooks/README.md`. |
| Kiro IDE and CLI | Planned for the steps Web cannot do (Analyze Requirements, the Correctness pass) | The hooks file includes triggers for IDE and CLI (`PostFileSave`, `PostTaskExec`, `PreCompact`, `PostCompact`), each with a Web twin where it mattered. See the table in `.kiro/hooks/README.md`. |
| Kiro Crew | Not used by us | We have no evidence of Kiro Crew in the repo. |

Honest note: the IDE-only task `detection-engine` task 15 ("Kiro IDE. Run Analyze Requirements and the Correctness pass") is still unchecked in `.kiro/specs/detection-engine/tasks.md` line 73. We wrote the code and tests on Web instead.

## 2. Kiro Web with an orchestrator and sub-agents

The final build ran on Kiro Web with one **orchestrator** agent that handed work to **planner**, **coder** and **semantic-reviewer** sub-agents. The planner wrote a plan with features, the coder implemented one feature at a time and committed it, and the semantic reviewer checked the result. This was told to us by the project owner. The repo shows the orchestrator in these places: `docs/kiro-log.md` line 434 ("Verified the orchestrator's hand analysis"), line 440 ("Release tag for the orchestrator to push"), and `docs/session-notes.md` lines 39 and 65 ("Open for the orchestrator", "orchestrator pushes tag"). Nothing in the repo records the planner or semantic-reviewer by name, so that part rests on the owner's word (see Gaps).

## 3. Custom agents (`.kiro/agents/`)

There are 3 custom agents, each with a prompt in `.kiro/agents/prompts/`.

| Agent | What it does | Limits |
|---|---|---|
| `sensor-engineer` (`.kiro/agents/sensor-engineer.json`) | Builds and tests the Kotlin charging sensor and the probe app. Hands TypeScript and Worker work back. | Pinned to model `claude-opus-4.8`. |
| `detection-auditor` (`.kiro/agents/detection-auditor.json`) | Read-only audit of `core/detection` against the spec and ADR 0005. Reports gaps and a verdict. | Cannot write files (`fs_write` denied). Shell is limited to an allow-list. |
| `pitch-writer` (`.kiro/agents/pitch-writer.json`) | Writes README and public text from the repo and the build log. Lists every factual claim for a human to check. | Can write only `README.md`, `docs/pitch/` and `.commit-message.txt`. |

Why: the detection engine and the sensor are the risky parts, so they get a strong model and a read-only second opinion. The pitch writer is fenced so it cannot touch code.

`.kiro/settings/cli.json` sets maximum reasoning effort for `claude-opus-4.8`. A test checks it matches the agents.

## 4. Hooks (`.kiro/hooks/`)

14 hook files hold 22 hooks. `.kiro/hooks/README.md` has the full map. Each hook, by file:

| File | Hook | Trigger | What it automates |
|---|---|---|---|
| `session-context.json` | session-context | SessionStart | Prints the current milestone, open tasks and latest field report when a session opens. |
| `privacy-guard.json` | privacy-guard | PreToolUse write | Blocks writes that store raw coordinates, phone numbers or names, or add forbidden Android permissions. |
| `secrets-guard.json` | secrets-guard (writes) | PreToolUse write | Blocks keys, tokens and .env values in files. |
| `secrets-guard.json` | secrets-guard (shell) | PreToolUse shell | Blocks shell commands that print, stage or copy secret files. |
| `repo-guards.json` | repo-guards (writes) | PreToolUse write | Blocks ignoring `/.kiro`, blocks skipped tests, asks before a new dependency. |
| `repo-guards.json` | repo-guards (shell) | PreToolUse shell | Blocks removing `.kiro`, asks before deleting tests or installing unapproved packages. |
| `repo-guards.json` | repo-guards (deletes) | PreToolUse delete | Asks before deleting a test file or anything under `.kiro`. |
| `paid-service-check.json` | paid-service-check | UserPromptSubmit | If a prompt mentions a new service, reminds "Budget is zero: confirm a free tier first". |
| `detection-tests.json` | detection-tests | PostToolUse write | After a write under `core/detection`, runs the fast-check suite and returns failures. |
| `file-checks.json` | kotlin-check (file save) | PostFileSave | Runs Kotlin unit tests after a `.kt` change (IDE, CLI). |
| `file-checks.json` | kotlin-check (write tool) | PostToolUse write | Same check for Kiro Web. |
| `file-checks.json` | demo-label-check (file save) | PostFileSave | Checks that simulated data in `tools/sim` is labelled simulated. |
| `file-checks.json` | demo-label-check (write tool) | PostToolUse write | Same, for Web. |
| `spec-sync.json` | spec-sync (agent, spec tools) | PostToolUse spec | After a spec change, keeps design.md and tasks.md in step and every property mapped to a test. |
| `spec-sync.json` | spec-sync (notice, file writes) | PostToolUse write | Notice for the same on Web. |
| `property-traceability.json` | property-traceability | PostTaskExec | Fails if any property P1 to P12 has no test, and regenerates `docs/traceability.md`. |
| `verify-on-stop.json` | verify-on-stop | Stop | Runs typecheck, lint, tests and the traceability check when code changed. |
| `property-suite-full.json` | property-suite-full | Stop (asks first) | Offers the full property suite at 2000 runs when detection tests changed. |
| `kiro-log.json` | kiro-log | Stop (agent) | Appends to `docs/kiro-log.md` what was done and which spec, hook or steering shaped it. |
| `push-to-main.json` | push-to-main | Stop (asks first) | If checks pass and the tree is dirty, asks, then commits and pushes. Refuses when secrets are found. |
| `compaction-notes.json` | pre-compaction-notes | PreCompact | Saves a snapshot to `docs/session-notes.md` before a chat is compacted. |
| `compaction-notes.json` | post-compaction-restore | PostCompact | Re-injects the notes after compaction. |

The hook scripts live in `.kiro/scripts/` and have tests in `.kiro/scripts/test/`.

## 5. Spec-driven development vs vibe coding

We used specs for the parts where a mistake is expensive, and moved fast without a spec for polish.

- **16 specs** in `.kiro/specs/`, each with `requirements.md` (EARS), `design.md` and `tasks.md`. A rule file, `.kiro/specs/README.md`, and a lint script (`.kiro/scripts/spec-lint.mjs`) keep them tidy.
- **Key specs.** `detection-engine` (18 tasks, properties P1 to P12), `sensor-android` (12 tasks, properties S1 to S8), `event-ingest` (11 tasks, properties I1 to I9), `alerts-and-light-alarm` (9 tasks, properties L1 to L12), `area-cells`, `demo-mode` (Judge mode), `material-redesign`, `app-map-insights`.
- **What the specs bought us.** The sensor spec turned "does a charging sensor survive the phone's battery killer?" into a measured question. `feasibility-probe` and the Samsung runs (`docs/probe/`) found that returning `true` from `onStopJob` made Android back off. The fix and its facts are in `docs/adr/0001-sensor-job-timeout.md` and `docs/kiro-log.md` line 434 onwards.
- **Where we did not use a spec (closer to vibe coding).** Late polish and fixes: the Lagos map opening position (`docs/adr/0062-phone-map-opens-on-the-lagos-core.md`), the release pipeline (`docs/adr/0061-real-release-pipeline.md`), the cut list (`docs/adr/0058-cut-list.md`). Those are recorded as ADRs plus commits tagged `[spec:none ...]`. Commit messages carry `[spec:<name> task:<n>]` so you can see which commits came from a spec.
- **When the plan changed.** ADR 0056 replaced GPS spot-finding with LGA and ward pickers after the owner reported GPS "doesn't work". ADR 0055 removed the Home Watch feature, with its own migration. Specs were amended, not abandoned (`station-mode` notes it).

## 6. Steering (`.kiro/steering/`)

16 files. Inclusion modes (from the front matter): 5 always, 5 fileMatch, 3 auto, 3 manual.

- **Always:** `product.md`, `tech.md`, `structure.md`, `privacy.md`, `definition-of-done.md`. These hold the product claims rule (never over-claim), the stack, and the privacy rules.
- **fileMatch (loaded when a matching file is open):** `event-time.md`, `android-background.md`, `detection.md`, `testing.md`, `copy.md`.
- **Auto (loaded by description):** `gridwatch-lessons.md` (exact facts about the earlier GridWatch and DumsorWatch projects, with a "never claim" line), `demo-mode.md`, `docs-servers.md`.
- **Manual slash commands:** `/release`, `/field-test`, `/judge-demo` (`release.md`, `field-test.md`, `judge-demo.md`).

Strategy: put hard rules (privacy, honesty about claims, free tier only) in always-on files, and put long how-to detail in files that load only when needed, to save context.

## 7. MCP

Config: `.kiro/settings/mcp.json`. Notes: `docs/mcp-servers.md`.

- `cloudflare-docs` (https://docs.mcp.cloudflare.com/mcp): answers Workers and Durable Objects questions. Smoke call verified, per `docs/mcp-servers.md`.
- `context7` (https://mcp.context7.com/mcp): current docs for Android, Kotlin, Compose, fast-check and H3. Library ids are in `.kiro/steering/docs-servers.md`.
- `github`: configured read-only, issues only, lockdown on, and **disabled** until a token is added.
- The `detection-auditor` agent has `context7` as its own MCP server. `.kiro/scripts/mcp-call.mjs` is a fallback tool caller, tested by `.kiro/scripts/mcp-check.mjs`.
- We chose not to add the Cloudflare API MCP server, because it can change account resources and the budget is zero.

## 8. Property-based testing

fast-check 4 (`web/package.json`) in `core/detection/test/`. Twelve properties, each in a test whose name starts with the property id. The generated table is in `docs/traceability.md` ("Detection properties P1 to P12"):

| Property | Meaning | File |
|---|---|---|
| P1 | A single unplug never alerts | `levels.test.ts` |
| P2 | Three or more phones in a tight window give Confirmed | `levels.test.ts` |
| P3 | Order and delay of events do not change the result | `whole.test.ts` |
| P4 | Duplicate events change nothing | `merge.test.ts` |
| P5 | Spread-out replugs never restore | `restore.test.ts` |
| P6 | A restore needs an outage first | `restore.test.ts` |
| P7 | More drops never lower the level | `levels.test.ts` |
| P8 | Shifting all times by a constant changes nothing | `whole.test.ts` |
| P9 | Simulated events never count | `merge.test.ts` |
| P10 | Noisy phones never confirm | `weights.test.ts` |
| P11 | Sparse data never confirms | `levels.test.ts` |
| P12 | No stale push | `decisions.test.ts` |

Sensor (S1 to S8), ingest (I1 to I9) and alert (L1 to L12) properties are also named in `docs/traceability.md`. The hook `property-traceability.json` fails the run if a property has no test. The hook `detection-tests.json` runs the suite after any change to the engine, and `property-suite-full.json` offers a 2000-run pass.

## 9. Kiro Powers

`powers/grid-sensing/` is a Power (manifest `plugin.json`, version 0.1.0, MIT). It packages three skills (`blackout-detection`, `charging-sensor`, `oem-battery-guide`) and the `context7` MCP server (`powers/grid-sensing/mcp.json`). Tests for it are in `.kiro/scripts/test/power.test.mjs`.

## 10. Skills (`.kiro/skills/`)

Three skills in the Agent Skills format, with scripts and tests (`.kiro/skills/README.md`):

- `oem-battery-guide`: exact steps per phone maker to stop the OS killing the sensor. Data in `core/shared/src/oem-guide.json`.
- `field-report`: turns a day of telemetry into `docs/field/YYYY-MM-DD.md`, checks gates, and opens bug specs.
- `release-apk`: tagged build, signed APK check, GitHub release, install page values. Used for the v1.0.0 release (`docs/adr/0061-real-release-pipeline.md`).

## 11. Other Kiro and agent files

- `.kiro/schedules/field-test.md`: the daily field test run as a Kiro Web scheduled task.
- `.kiro/scripts/` and `.kiro/approved-dependencies.json`: tools and the dependency allow-list that the guard hooks read.
- `.agents/skills/hallmark/`: a design skill added during the redesign (commit "Hallmark Midnight", 2026-11-16). It is third party. See `docs/submission/disclosure.md`.

## Gaps for the human

1. The orchestrator, planner, coder and semantic-reviewer setup is not recorded in the repo by those names, except "orchestrator". Add your own one or two sentences, and a screenshot of the Kiro Web session if you can.
2. No Kiro IDE or Kiro CLI session evidence exists in the repo. Do not claim it. The `.kiro/settings/cli.json` file and IDE-only hook triggers are prepared for them, not proof of use.
3. No Kiro Crew evidence.
4. The 22 hooks fire on Kiro Web only for 5 trigger types. The write-up should not claim file-save hooks ran on Web.
5. Check on app.kiro.dev that the hooks, agents and MCP servers actually load from the repo folder. `docs/mcp-servers.md` and `docs/kiro-log.md` line 101 list this as "not verified".

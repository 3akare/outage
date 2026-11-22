# Human checklist

Things only a person can do. Deadline: **Dec 4 2026, 2:00 pm PST**. Today the plan was written on 2026-11-22.

## Before you record
- [ ] Merge the branch `feat/kiroween-submission-ready` into `main`.
- [ ] Push the tag: `git tag v1.0.0 && git push origin v1.0.0`. Wait for the `release` workflow to go green (`docs/adr/0061-real-release-pipeline.md`, `docs/deploy.md` section 7).
- [ ] Open https://github.com/3akare/outage/releases/latest and check `outage-1.0.0.apk` is there.
- [ ] Download the APK. Run `node .kiro/skills/release-apk/scripts/apk-info.mjs outage-1.0.0.apk --version 1.0.0 --url https://github.com/3akare/outage/releases/download/v1.0.0/outage-1.0.0.apk --json`.
- [ ] Put `APK_URL`, `APK_VERSION`, `APK_SIZE_BYTES` and `APK_SHA256` in `web/wrangler.jsonc` under `vars`. Commit. Run the `deploy-worker` workflow. Open `/install` and check.
- [ ] Optional but best: add the four signing secrets before tagging, so the release is signed with your own key (see the key-change warning in ADR 0061).
- [ ] Optional: add `FIREBASE_CONFIG_B64` so push works in the release build (`docs/deploy.md` section 6).

## Real phone test (an agent cannot do this)
- [ ] Install the APK on a real Android phone.
- [ ] First screen opens. Tap **Try Judge mode**. Run **Unplug my phone** with a real charger.
- [ ] Settings, About, **Try Judge mode** also works.
- [ ] Pick a spot (LGA, then ward). Map opens on Lagos.
- [ ] Test the Light Alarm from Settings.
- [ ] Note any bug and fix it before recording.

## Repo (the token used by agents cannot do this)
- [ ] GitHub repo, About: add a short description, the website `https://outage-api.bakaredavid007.workers.dev`, and topics (for example `kiroween`, `kiro`, `android`, `cloudflare-workers`, `power-outage`, `lagos`).
- [ ] Confirm the licence shows as MIT in the About box (file `LICENSE`).
- [ ] Confirm the repo is **public**.
- [ ] Confirm `/.kiro` is in the repo on GitHub and is not in `.gitignore`.
- [ ] Confirm no APK, keystore or `google-services.json` was committed.

## Video
- [ ] Record on the real Android phone, following `docs/submission/demo-video-script.md`.
- [ ] Under 3:00. No copyrighted music.
- [ ] Upload to YouTube as **Public**. Put the repo link and live link in the description.

## Devpost (kiroween.devpost.com)
- [ ] Create the submission. Pick the category (recommended: Frankenstein, see `docs/submission/category.md`). Re-read the live rules page first.
- [ ] Paste the text from `docs/submission/description.md`.
- [ ] Add the Kiro write-up from `docs/submission/how-kiro-was-used.md`. Fill the gaps listed at its end with your own words.
- [ ] Add the repo link, the working app URL (https://outage-api.bakaredavid007.workers.dev) and the YouTube link.
- [ ] Add testing steps from `docs/submission/judge-testing.md`.
- [ ] Add the pre-existing code note from `docs/submission/disclosure.md`.
- [ ] Submit before Dec 4 2026, 2:00 pm PST. Do not wait for the last hour.

## Bonus prizes (optional)
- [ ] Social Blitz: post `docs/submission/social-post.md`. It starts with `#KiroweenHackathon26`.
- [ ] Blog: publish `docs/submission/blog-post.md` (it says it was written for Kiroween 2026) and add the link.
- [ ] Best Startup: needs the founder name, LinkedIn and a startup website. Only you can supply these.
- [ ] Student, Ghost of Kiroween Past, Kiro Crew App: check on the Devpost page whether you qualify. Do not claim what you cannot show.

## Evidence for Kiro use
- [ ] Take a screenshot or short clip of the Kiro Web session showing the orchestrator and sub-agents. The repo does not have this.
- [ ] Check that hooks, agents and MCP servers load in Kiro from this repo (`docs/mcp-servers.md`, "What the human must do").

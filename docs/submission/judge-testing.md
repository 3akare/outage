# Testing Outage (for judges)

No login and no setup. You do not need an Android phone to test it.

## Option 1: the web app (any phone or laptop)

1. Open https://outage-api.bakaredavid007.workers.dev
2. Tap **Try the app in your browser**, or go straight to https://outage-api.bakaredavid007.workers.dev/app/simulate
3. The banner says "Simulated". This is on purpose. It is a made-up blackout run by the real detection engine.
4. On the Now tab, tap **Replay a blackout here**. Watch the area go from power on, to possible, to confirmed, to restored. You can also tap **Settings**, then **Replay a blackout**.
5. Tap a block on the map to see its status. Open the Insights tab for the numbers.

Other pages: `/areas`, `/install`, `/privacy`.

## Option 2: the Android app

Needs Android. The app is Outage 1.0.

1. On your phone open https://github.com/3akare/outage/releases/latest and download `outage-1.0.0.apk` (direct link once the release exists: https://github.com/3akare/outage/releases/download/v1.0.0/outage-1.0.0.apk). The `/install` page on the live site shows the size and checksum once the owner has set them.
2. Open the file. If Android asks, allow "Install unknown apps" for your browser or Files app. Then tap Install.
3. Open Outage. The first screen says "Your charger is a power sensor".

You can use the app now with no sign-in.

## Judge mode

Judge mode is a guided demo inside the app. It uses simulated data and needs no permission and no network.

- **From the first screen:** tap **Try Judge mode**.
- **Any time later:** tap **Settings** (bottom bar), find the **About** group, tap **Try Judge mode**.

Then pick one:

- **Watch a recorded outage.** Play, pause, restart, and change speed. A panel called "How sure is Outage?" shows the numbers the engine used.
- **Unplug my phone.** Unplug your charger. Your phone joins the simulated neighbours, and Outage shows when it reaches Confirmed. Plug back in to see Restored and the demo Light Alarm. No charger handy, or on an emulator? Tap **Simulate unplug**, then **Simulate plug back in**. These buttons are labelled simulated.
- **How it works.** A short explanation.

Tap **Leave Judge mode** to exit. Code: `android/outage/app/src/main/kotlin/app/outage/ui/DemoScreens.kt`. Design: `docs/adr/0046-judge-mode-in-the-app.md`.

## What is real and what is simulated

- Judge mode and the web app at `/app/simulate`: simulated, always labelled.
- The Android sensor, the Light Alarm, the area pickers and the map use the real phone and the real server.
- Real blackout data depends on how many phones are installed. If few phones are running, most areas show "no data". That is honest, not a bug.
- Push alerts only work in a build that has the Firebase config. If a build has none, the app says "Push is not set up on this build".

## Quick check list

- [ ] Web app replays a blackout end to end.
- [ ] Android app installs and opens.
- [ ] Judge mode opens from Settings, About.
- [ ] Unplugging your charger moves your phone to "lost power" in Judge mode.
- [ ] Settings, Delete my data is there.

# End-to-end real-data test

This test checks the path the real app uses, with no made-up data.

## What it does

`web/test/e2e-real-data.test.ts` starts the real Worker and its Durable Objects locally (Wrangler test harness, no network, no account). It registers about 25 fake phones in five Lagos wards and posts sensor events through the same API the app uses (`/v1/register`, `/v1/events`, `/v1/follow`, `/v1/unfollow`, `/v1/delete`):

- Opebi, Ikeja: six phones lose power and stay out (Out).
- Adeniran-Ogunsanya, Surulere: five phones lose power, then get it back (Back). The test then cuts and restores it again and checks two history rows.
- Apapa: four phones watching, power never cut (On).
- Papa-Ajao, Mushin: one of six phones loses power.
- Apelehin, Shomolu: two phones, under the three-phone floor (no data).

It then reads `/api/map.json`, `/api/v1/public/area/:slug` and `/api/v1/public/cell/:cell/outages` and checks every answer, including that the map holds all 4,968 land cells and every ward cell the app can pick.

## Run it

It is part of the normal TypeScript tests, about 3 seconds:

    npm run test:ts          # or: cd web && npx vitest --run test/e2e-real-data.test.ts

Wrangler needs a writable home. In the sandbox: `HOME=/projects/sandbox/.toolchain/home XDG_CONFIG_HOME=$HOME/.config`.

## Recorded answers and the Android tests

Run with `RECORD_E2E_FIXTURES=1` to save the real answers to `core/shared/fixtures/e2e/` (the map keeps the five local governments of the recording, about 250 KB). Do this only when the server's shape changes, then commit the files.

`android/outage/app/src/test/kotlin/app/outage/e2e/RealDataPathTest.kt` feeds those files into the app's own map parser, map source, map colouring, status sync, Now loader, Power Log parser, ingest API and follow body builder. It never reads `lagos-states.json`.

    cd android/outage && ./gradlew :app:testDebugUnitTest --offline --tests 'app.outage.e2e.*'

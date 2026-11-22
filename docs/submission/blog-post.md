# Blog post (for the Blog bonus)

Publish this on dev.to, Medium, Hashnode or your own site. The post says it was written for Kiroween 2026. Add the public link on Devpost.

---

# Outage: using a phone charger as a power-grid sensor

*I wrote this post for Kiroween 2026, the Kiro hackathon.*

## The problem
In Lagos the power goes out many times a day. When it comes back, people shout "Up NEPA!". But when it goes, I never know if it is only my house or the whole area. I wanted a live answer without asking anyone to report anything.

## The idea
A phone on a charger knows when the power stops. If many phones in one area lose power in the same second, that is a blackout. Outage listens for that. When enough phones agree, it marks the area as out. When they start charging again, it marks it as restored and can ring a loud Light Alarm.

The idea is not new. GridWatch (2014) and DumsorWatch (Accra, 2018) tried it. Their phone apps lost users over time. I took the idea and built it fresh. I copied no code.

## How it works
1. The Android app sees the charger stop (`android/outage/app/src/main/kotlin/app/outage/sensor/`).
2. It sends a small event to one Cloudflare Worker. The event has a hexagon id, not a location.
3. One Durable Object per area runs the detection engine (`core/detection/`). It asks how likely it is that this many phones stopped by luck.
4. An area is public only when three or more phones agree.
5. The map shows Lagos by local government and ward, from GRID3 boundary data.

## Building it with Kiro
I used Kiro Web. Before I wrote code, I wrote specs for the hard parts: the detection engine, the charging sensor and event ingest. They have requirements, a design and tasks. I wrote steering files for the rules I never want broken: no exact location, no new paid service, never claim more than we measured. Hooks enforce those rules. One blocks writes that store private data. One blocks secrets. One runs the property tests after every change to the engine.

I tested the engine with property-based tests (fast-check). For example: one phone unplugging never raises an alert, and shifting all times by a constant never changes the result.

On the Android side, a feasibility probe app (spec `feasibility-probe`) found that returning `true` from `onStopJob` made Android back off. The fix is in `docs/adr/0001-sensor-job-timeout.md`.

Everything is in the open: [github.com/3akare/outage](https://github.com/3akare/outage). The Kiro notes are in `docs/submission/how-kiro-was-used.md`.

## Try it
- Web: https://outage-api.bakaredavid007.workers.dev/app/simulate (a simulated blackout)
- Android: https://github.com/3akare/outage/releases/latest, then tap "Try Judge mode"

## What is not done
Tecno and Infinix phones are not tested yet. Real crowd data is thin, so most areas show "no data". I say so in the app.

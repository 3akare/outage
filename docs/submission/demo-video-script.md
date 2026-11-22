# Demo video script (under 3:00)

Rules from the Kiroween page: public on YouTube, **under 3 minutes**, shows the project running **on the device it was built for (an Android phone)**, and **no copyrighted music**. Use no music, or music you made or that is free to use with a licence you can show. Record the phone with the phone's screen recorder, and use voice over. Target 2:40 so there is a safety margin.

Say the lines in plain English. Slow is fine.

| Time | Scene | On screen | Voice over | Judging criterion it serves |
|---|---|---|---|---|
| 0:00 to 0:15 | Hook | Real phone, the lights going out in the room (or a short clip of a dark street), then the phone on a charger | "In Lagos the power goes many times a day. Is it only my house, or my whole area? Nobody can tell. Outage uses the one thing that is already plugged in: your phone charger." | Impact, Presentation |
| 0:15 to 0:35 | The idea | Phone screen: the first screen "Your charger is a power sensor". Then the diagram in `README.md` ("How a blackout travels") | "When power fails, every charging phone stops charging in the same second. Outage reads that, and when enough phones agree in one area, it confirms a blackout. Nobody types a report." | Innovation, Impact |
| 0:35 to 1:05 | Real phone, Judge mode | Real Android phone. Tap **Try Judge mode**. Open **Unplug my phone**. Unplug the real charger on camera. Show your phone dot go off and the state go Possible, then Confirmed. | "This is Judge mode, built so anyone can try it in a minute. I unplug my real charger. My phone joins the simulated neighbours. Three phones lost power together, so Outage says Confirmed." | Design, Technological Implementation, Presentation |
| 1:05 to 1:25 | Power returns | Plug back in. Show Restored and the demo Light Alarm. Tap **How sure is Outage?** and show the numbers. | "Plug back in and it confirms power is back, and rings the Light Alarm. This panel shows the maths: how many phones, and the chance it is just luck." | Technological Implementation |
| 1:25 to 1:50 | The real app | Real phone: Now tab, Map tab (Lagos hexagons), History. Pick a spot: Settings, then the LGA and ward picker. | "Out of Judge mode, the app shows your area on a Lagos map. You pick one of 20 local governments and 376 wards. No GPS needed." | Design, Impact |
| 1:50 to 2:05 | The web | Laptop or phone browser at https://outage-api.bakaredavid007.workers.dev/app/simulate. Tap **Replay a blackout here**. | "No Android phone? The same app runs in any browser, with a simulated blackout, so anyone can judge it." | Presentation, Impact |
| 2:05 to 2:30 | Built with Kiro | Screen: the `.kiro` folder tree, `.kiro/specs/detection-engine/`, a hook file, `docs/traceability.md` P1 to P12, then the Kiro Web session | "We built it in Kiro. Sixteen specs set the rules before code. Sixteen steering files hold the privacy and honesty rules. Twenty-two hooks block secrets and private data and run the tests. Three custom agents. And twelve properties tested with fast-check, so the engine never alerts on one phone." | Technological Implementation |
| 2:30 to 2:45 | Close | Landing page, the repo link, the category | "Outage: a phone charger as a power-grid sensor. Frankenstein: phone hardware, statistics, hexagons, Lagos boundaries and edge compute, stitched into one. Try it at the link below." | Presentation, Innovation |

## Checks before you record
- Use the real phone for scenes 3 to 5. Do not fake them on an emulator. This is what the rules ask for.
- Keep the "Simulated" banner visible. Do not call simulated data real.
- Do not say Outage found a real blackout unless you recorded one.
- Do not show a token, a keystore or `google-services.json`.
- No copyrighted music. If you add music, use only audio you have the right to use.
- Count the length in the final export. It must be under 3:00.
- Upload as Public on YouTube. Put the repo link and the live link in the description.

## Numbers used above, with their source
- 16 specs: `.kiro/specs/`. 16 steering files: `.kiro/steering/`. 22 hooks in 14 files: `.kiro/hooks/`. 3 agents: `.kiro/agents/`.
- 12 properties: `docs/traceability.md`.
- 20 LGAs and 376 wards: `docs/adr/0056-lagos-lgas-wards-and-cells.md`.

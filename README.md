# Spent (formerly Tally)

Personal Android app to follow monthly spending.

- Monthly plan: salary, fixed costs (rent, car loan, Egypt transfer) and spending limits per category.
- Home: what's left to spend this month, a daily allowance, what you'd save, and each category's bar.
- Card payments are logged by themselves from ADCB / ADIB (and other UAE banks) / Google Wallet / bank SMS notifications (turn on notification access once). The same purchase reported by two apps within 10 minutes counts once; two equal payments from the same app are both kept. Bank messages that only might be a spend wait under "Did you spend these?".
- Add any cash spend with +. Tap a spend to fix its category; Tally remembers the shop next time.
- Battery: no background service or polling — Android only wakes the app when a notification arrives.

The APK is built by GitHub Actions on every push and published to the `latest` release.
- Reliable tracking: if a battery saver disconnects notification reading, Spent rebinds and logs payments still in the notification shade; each notification is handled once, even across restarts; data is written immediately.
- Backup / Restore (Monthly plan screen): one JSON file with all spends, the plan and learned shops.
- Investments: own screen with the total invested since the start, each month's amount and every payment; add any amount by hand with +.
- PDFs: "PDF" on the home screen saves the shown month's spends; "PDF" on Investments saves all invested money. Made on the phone, no internet.
- Investments are independent: their own list (moved out of spends on first launch), put in / took out, type (gold, stocks, National Bonds…), UAE or Egypt, AED or LE, any past date, and their own PDF.
- Motion (Motion.kt): totals roll digit by digit, bars and lists glide, cards spring when pressed. Runs only on a change, never loops.
- Look (Ui.kt, Home.kt): dark hero with a salary ring, an icon and colour per category, slide-up sheets. Font: Figtree (SIL OFL 1.1). Icons: Lucide (ISC).
- Colours (Colours.kt): six palettes, picked with the palette button on the home screen.
- Payment card (PayCard.kt): when a payment is logged from a notification, an animated card comes up over the current app for about 5 seconds (needs "Display over other apps"; paid while locked = shown at the next unlock). Switch and "Try it" are in Plan.

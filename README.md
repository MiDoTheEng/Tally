# Dirham

Personal Android app to follow monthly spending.

- Monthly plan: salary, fixed costs (rent, car loan, Egypt transfer) and spending limits per category.
- Home: what's left to spend this month, a daily allowance, what you'd save, and each category's bar.
- Card payments are logged by themselves from ADCB / Google Wallet / bank SMS notifications (turn on notification access once). The same purchase seen twice within 10 minutes counts once.
- Add any cash spend with +. Tap a spend to fix its category; Dirham remembers the shop next time.
- Battery: no background service or polling — Android only wakes the app when a notification arrives.

The APK is built by GitHub Actions on every push and published to the `latest` release.

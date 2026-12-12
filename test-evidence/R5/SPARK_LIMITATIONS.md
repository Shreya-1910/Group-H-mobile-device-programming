# R5 Spark Limitations

Firebase Auth and Firestore client SDKs can share data subject to Rules and quotas. Room is a local cache/outbox; WorkManager and Android notifications are device-local best effort.

Without a trusted backend, there is no reliable server-originated push/retry/grouping or server-scheduled reminder. Client-triggered points processing cannot guarantee a one-hour SLA if no device runs. Offline appeal compose time is not authoritative and may expire before synchronization; five-working-day queues need scheduled trusted execution. Rules cannot prove physical attendance or append an audit entry after a write is denied. Club/Admin clients remain a trust boundary for evidence Rules cannot verify.

Cloud Functions were not deployed, but functions/index.js, firebase.json Functions configuration, Android Functions dependency/emulator wiring and CheckInClaimRepository remain. The repository still calls submitMissingCheckInClaim. Full Spark-only integration is unresolved for that callable. Do not claim all Functions dependencies were replaced.

Rules suite reports 12/12 passing; expression-budget warnings remain. Essential: provision/verify local role profiles, fix and test second-device sync, test offline appeal sync and reminder delivery, review Rules warnings, decide callable handling, and capture missing evidence listed in SCREENSHOT_INDEX.md. Optional enhancements include configurable targets, notification grouping, cache-age UI and secondary exception cases.

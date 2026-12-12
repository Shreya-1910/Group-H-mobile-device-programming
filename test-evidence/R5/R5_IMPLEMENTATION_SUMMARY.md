# R5 Implementation Summary

This report uses R5-S1 through R5-S17 in docs/research.md and the evidence currently in the project. It does not claim live-cloud testing.

## Status

- Main workflow implementation exists across all 17 stories. The detailed traceability file distinguishes Delivered from Partially delivered and lists missing acceptance exceptions.
- The project contains 58 Android screenshot PNGs across all 17 story folders.
- Recorded Gradle debug build and JVM test task: BUILD SUCCESSFUL (12 Dec 2026). Recorded Firestore Rules tests: 12/12 passed (13 Dec 2026) in an isolated emulator. Expression-budget warnings remain.
- Earlier Android role workflows were exercised sequentially on one emulator with local synthetic data. The second AVD Student 1 login showed “This account has no role yet,” so cross-device testing is incomplete. The available evidence does not independently establish that all four local Auth users and role profiles were provisioned.
- No live Cloud Firebase end-to-end test, production Rules publication, or Functions deployment is recorded.

## Architecture and constraints

Firebase Auth identifies users; Firestore is intended as shared online source of truth; Room v6 is a local points cache and pending-appeal queue. Firestore repositories, deterministic ledger IDs, Rules checks, attendance/points processing, corrections, reversals, appeals, audit and in-app notifications are present. WorkManager and Android notifications are device-side best effort.

Cloud Functions have not been deployed, but Functions source/configuration and Android dependency remain. CheckInClaimRepository still calls a callable function. Full Spark-only integration therefore has an unresolved callable dependency.

## Detailed records

- [Change log](R5_CHANGELOG.md)
- [Requirements traceability](REQUIREMENTS_TRACEABILITY.md)
- [Screenshot inventory](SCREENSHOT_INDEX.md)
- [Test report](TEST_REPORT.md)
- [Spark limitations](SPARK_LIMITATIONS.md)
- [Emulator and team Firebase guide](DEPLOYMENT_GUIDE.md)

## Readiness

Not ready to claim complete submission verification or cloud integration. Essential outstanding work includes emulator role provisioning, second-device listener testing, offline appeal synchronization, reminder delivery, Rules warning review, and a decision for the remaining callable dependency. No application source or production data was changed during this documentation task.

# R5 Test Report

## Environment / account provisioning

Recorded Android UI testing used local Auth and Firestore emulators with synthetic data. Earlier notes report Student 1, Student 2, Club and Admin flows sequentially on one AVD. An Auth emulator export or seeding log proving four separate local users and matching role/club profiles is not available. Second AVD Student 1 login showed “This account has no role yet”; the cross-device test is incomplete. No live cloud Firebase E2E, production data change or Rules deployment was performed.

## Build and automated results

- Gradle: gradlew.bat --no-daemon --console=plain testDebugUnitTest assembleDebug was recorded BUILD SUCCESSFUL on 12 Dec 2026. Confirms debug build and JVM test task; detailed test count/log not retained.
- Firestore Rules: direct Node suite against isolated Firestore Emulator project demo-scpd-r5 reported 12 passed, 0 failed on 13 Dec 2026. Source: rules-tests/rules.test.js. The npm test CLI wrapper stalled after a remote MOTD/config warning; direct run completed.
- Rules expression-budget warnings remain on some denied write paths. Instrumented Android source tests exist, but no successful instrumentation run is recorded.

## Workflow results

| Scenario | Result / limits |
|---|---|
| Student 1 total/history/correction readback | Partial; S01/S02/S14. Admin 4-to-3 correction then Student saw 3 after account switch on same AVD, not simultaneous listener. |
| Student 2 pending/no-credit | Shown in S03/S04; account provisioning not independently evidenced. |
| Club manual/verified attendance and credit status | Synthetic flow shown in S04/S12; manual transaction also Rules-tested. |
| Duplicate credit prevention | Rules duplicate denial passed; no simultaneous UI submission test. |
| Admin suspicious flag/review/invalidation/reversal | Synthetic flow shown; original credit retained. |
| Appeal/Admin grant/new credit | S06 after fix; initial failed submit preserved; natural language note not separately tested. |
| Cancellation | S08 synthetic event had no bookings; attendee notice not tested. |
| Offline points view/reconnect | S07 partial; queued operation synchronization untested. |
| Notification fallback | S17 partial; in-app list with system notices disabled, no remote push/retry. |
| Reminder delivery | Not tested. |
| Cross-device live updates | Incomplete; second AVD Student 1 missing role profile prevented login. |
| Offline appeal queue / Room account isolation | Not tested. |

Rules suite covers self-award and ledger edit denials, role/club access, manual attendance/audit, verified credit and duplicate denial, unverified no-credit, reversal/duplicate reversal, appeal privacy/grant, suspicious review and approved-point correction. These are Rules-unit contexts, not Android Auth account tests.

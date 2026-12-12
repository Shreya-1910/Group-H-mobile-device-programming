# R5 Implementation Change Log

## Git evidence limitation

This project snapshot has no .git directory; Git reports “not a git repository.” A reliable diff cannot identify which files were newly created, modified, replaced, or deleted. The inventory below lists current R5-related files; it does not claim each was changed in this work. No deleted-file list can be verified.

| Current files | Purpose and related stories |
|---|---|
| app/src/main/java/com/mdpgroup08/scpd/data/repository/PointsRepository.kt, AttendanceRepository.kt, AppealRepository.kt, AdminRepository.kt, NotificationRepository.kt, FirebaseEventRepository.kt | Firestore points ledger, attendance, appeals, Admin corrections/reversals, audit and in-app notifications; S1-S6, S8-S17. |
| app/src/main/java/com/mdpgroup08/scpd/viewmodel/PointsViewModel.kt, AppealViewModel.kt, AttendanceViewModel.kt, AdminViewModel.kt, NotificationsViewModel.kt, StudentRemindersViewModel.kt | R5 screen state, processing and reminder coordination. |
| app/src/main/java/com/mdpgroup08/scpd/ui/student/PointsScreen.kt, NotificationsScreen.kt; ui/club/AttendanceScreen.kt; ui/admin/AdminScreen.kt; ui/navigation/RoleHomes.kt | Student, Club and Admin R5 views. |
| app/src/main/java/com/mdpgroup08/scpd/data/model/PointsEntry.kt, PointsHistoryItem.kt, Appeal.kt, Attendance.kt, AuditEntry.kt, AppNotification.kt | Ledger, appeal, attendance, audit and notification models. |
| app/src/main/java/com/mdpgroup08/scpd/data/local/LocalR5Points.kt, PendingAppealRecord.kt, PendingAppealDao.kt, AppDatabase.kt, CheckInSyncWorker.kt, CheckInSyncScheduler.kt, PointsProcessingWorker.kt | Room cache/outbox, migrations and device work. Room is not authoritative. Version 5-to-6 migration clears old synthetic local point entries. |
| firestore.rules, firestore.rules.backup, firestore.indexes.json | Role/relationship checks, deterministic ledger restrictions, appeals, audit, notifications and indexes. Emulator tests only; no production publish. |
| firebase.emulator.json, rules-tests/package.json, rules-tests/rules.test.js | Emulator config and 12 reported passing Rules cases. |
| app/build.gradle.kts, ScpdApplication.kt, AppContainer.kt | Shared Firebase wiring, emulator opt-in and dependencies; may affect teammates' R1-R4 behavior. |
| functions/index.js, firebase.json, CheckInClaimRepository.kt, ScpdApplication.kt | Legacy Functions code/config/client remain; missing-check-in submission still calls a function. No deployment is evidenced; replacement is incomplete. |

Gradle testDebugUnitTest and assembleDebug were recorded successful. Firestore Rules tests were recorded 12/12. Android workflow evidence is summarized in TEST_REPORT.md. No live cloud test is recorded.

## Shared-file impact

Firestore Rules and indexes govern shared collections and all roles. App initialization, dependency injection, Gradle Firebase settings and repositories are shared runtime paths that can affect R1-R4/R6. Those scopes were not comprehensively tested here.

## Documentation changes in this task

Created R5_IMPLEMENTATION_SUMMARY.md and R5_CHANGELOG.md; updated REQUIREMENTS_TRACEABILITY.md, SCREENSHOT_INDEX.md, TEST_REPORT.md, SPARK_LIMITATIONS.md and DEPLOYMENT_GUIDE.md. No application source was changed.

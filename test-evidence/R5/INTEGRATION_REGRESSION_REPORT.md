# Integration Regression Report

## Status

Mandatory R1-R6 regression has not been completed. The workspace has no .git directory, so branch, commit history, teammate contribution baseline and uncommitted work cannot be established. The local current Rules file and local backup differ substantially; neither is verified as the deployed production version. The Firebase CLI attempt to retrieve deployed Firestore Rules failed. The instructions require stopping and obtaining the exact production Rules before proposing a merge.

The prior R5 UI checks were local-emulator workflows, not teammate regressions. A successful build is not evidence that R1-R6 functionality works.

| Requirement | Existing functionality | R5 impact | Test performed | Baseline result | Integrated result | Remaining concern |
|---|---|---|---|---|---|---|
| R1 | Event creation, approval, rejection code present | Shared event Rules/repositories | Inspection only; workflow not run | Not established | Not tested | Rules diff broad; need production comparison and isolated event-flow regression. |
| R2 | Marketplace and booking code present | Shared events/bookings/indexes | Not tested | Not established | Not tested | Capacity, cancellation and index compatibility unknown. |
| R3 | QR/manual check-in code and tests present | Attendance schema and Rules | Prior manual-attendance Rules case only | Not established | Not tested | QR scan flow and schema compatibility not regressed. |
| R4 | Offline check-in and claims code present | Shared Room migration/sync worker | Inspection only | Not established | Not tested | CheckInClaimRepository still invokes a Cloud Function; DB migration behavior untested. |
| R5 | Points, appeal and correction flows present | Direct R5 implementation | 12/12 Rules suite previously reported; sequential Android UI previously recorded | No Git baseline | Prior local-emulator tests; two-device attempt blocked by missing role | Offline queue, reminders, real roles, expression warnings and cloud unverified. |
| R6 | Role/account/admin code present | User/profile Rules and shared auth paths | Limited prior Rules cases only | Not established | Not tested end-to-end | Role casing/schema compatibility unknown without deployed Rules/profile comparison. |

## Build and test status

A current Gradle testDebugUnitTest/assembleDebug run was started; result will be recorded after completion. Previous run was reported successful. The prior isolated Rules suite was reported 12/12 pass with expression-budget warnings. No candidate merged production Rules exist yet, so regression testing against such a candidate is not done.

## Production safety

No verified production Rules backup or production index snapshot was created because they could not be retrieved. Local firestore.rules.backup is not represented as a production backup. No production account was used; no production read/write, deployment, Auth mutation, billing change or cloud screenshot occurred.

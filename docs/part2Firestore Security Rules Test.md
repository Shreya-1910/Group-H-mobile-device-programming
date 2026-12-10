## Firestore Security Rules Test Table (Rules Playground)

Each case has a Deny test (the request must be refused) and an Allow control (a valid request must succeed), to show the rules block the right requests rather than everything.

| # | Test case | Deny test | Allow test (control) | Result |
| :---- | :---- | :---- | :---- | :---- |
| 1 | Student vs club event creation | Student tries to create an event | Club creates its own `DRAFT` event | PASSED |
| 2 | Club editing status and points | Club changes a pending event directly to `APPROVED` | Admin approves / Club edits a `DRAFT` | PASSED |
| 3 | Student booking isolation | StudentA reads StudentB's booking | StudentA reads their own booking | PASSED |
| 4 | Forged UID and booking a full event | Book with another user's UID / book a full event | Book with own UID / book an event that is not full | PASSED |
| 5 | Direct writes to personal points | Student writes / edits `/pointsEntries` | Student reads their own points records (read) | PASSED |
| 6 | Role restriction at registration | Register with `role: CLUB` | Register with `role: STUDENT` | PASSED |
| 7 | Audit log tamper protection | Edit or delete an existing `/auditLog` entry | Admin / Club adds an audit log entry | PASSED |
| 8 | Cross-club attendance isolation | Club A reads Club B's `checkIns` records | Club A reads Club A's `checkIns` records | PASSED |
| 9 | Admin approval and audit log | Approve (`APPROVED`) without a matching audit log write | Approve (`APPROVED`) with a matching audit log write | PASSED |
| 10 | Unauthenticated access | Unauthenticated (`auth == null`) read | Signed-in user reads the event list / details | PASSED |
| 11 | Event secret isolation (R6-S7 AC1) | Student / Club B reads Club A's secret | Club A reads its own event's secret | PASSED |
| 12 | Locked after submission (R1-S6, S7) | Club edits points / time of a `PENDING` event | Club edits fields of a `DRAFT` event | PASSED |
| 13 | Event creation field limits (R1-S1) | Create `APPROVED` event / points = 11 / capacity = 0 | Create a valid `DRAFT` event | PASSED |
| 14 | Admin approval limits (R1-S4, S5) | `approvedPoints` > requested, or event has already started | Admin validly approves a `PENDING` event | PASSED |
| 15 | Club forging an audit entry (R6-S20) | Club pre-creates `/auditLog/event_X_decision` | Admin creates the decision audit log | PASSED |
| 16 | Check-in forgery defence (R3-S10, S17) | Student creates a check-in with `status: VERIFIED` | Student creates a check-in with `status: PENDING` | PASSED |
| 17 | Manual check-in reason limit (R3-S6) | Club marks present with no reason, or a reason under 3 characters | Club marks present with a valid reason | PASSED |
| 18 | Booking cut-off and role (R2-S4, S10) | Book within 2 h of the start / Club account books | Book before the cut-off | PASSED |

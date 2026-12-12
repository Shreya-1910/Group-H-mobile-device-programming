# R5 Requirements Traceability

Sole checklist: R5 in docs/research.md. Implementation status describes main functionality; missing exceptions are listed. Testing status is separate. A Passed status does not mean every exception passed.

| Story ID | User Story | Priority | Implementation Status | Testing Status | Achieved Functionality | Missing Functionality | Screenshot Evidence |
|---|---|---|---|---|---|---|---|
| R5-S1 | Total points on home screen | Must | Delivered | Partially tested | Home balance before/after credit and reversal/appeal states. | No-cache retry and same-event net-zero edge. | S01_01_student_home_before_credit.png; S01_02_student_home_after_appeal.png |
| R5-S2 | Points history | Must | Delivered | Partially tested | History rows/status shown. | 20-item paging and renamed event title. | S02_01_points_history.png |
| R5-S3 | When points will be added | Must | Partially delivered | Partially tested | Pending reason shown; unverified Student 2 has no credit. | 1-hour guarantee, 7-day contact and 24-hour warning. | S03_pending_points_explanation.png; S03_student2_home.png |
| R5-S4 | Points only for genuine attendance | Must | Delivered | Partially tested | Verified attendance credited; unverified student not credited; duplicate denied in Rules. | Concurrent, zero-point, late-verification edges. | S04_01_club_verified_attendance.png; S04_02_student1_credit.png; S04_03_student2_no_credit.png |
| R5-S5 | Reversal of points | Must | Delivered | Partially tested | Linked reversal, retained credit, lower balance and notice; duplicate denied in Rules. | Badges/levels; cancellation/offline edge. | S05_*; S15_04_student_reversal.png |
| R5-S6 | Appeals | Nice | Delivered | Partially tested | Student submit, Admin queue/grant, new credit. | Offline queue, overdue/rejected/attendance appeal; prose note not separately captured. | S06_* |
| R5-S7 | Points offline | Must | Delivered | Partially tested | Cached view and reconnect. | Queued sync, stale warning, account isolation. | S07_01_points_offline_cached.png; S07_02_connectivity_restored.png |
| R5-S8 | Cancelled event | Must | Partially delivered | Partially tested | Reasoned Club cancellation; absent from later Marketplace. | Pending cancelled reason, attendees notice, reversal after credit, postponement. | S08_* |
| R5-S9 | Points cannot be changed directly | Must | Partially delivered | Partially tested | No Student award controls; Rules deny self-award/edit. | Denied-attempt audit and repeat flag. | S09_student_points_no_award_controls.png |
| R5-S10 | Progress and categories | Nice | Partially delivered | Partially tested | Progress and category views shown. | Configurable/no-target/over-target/category edge. | S10_* |
| R5-S11 | Credit notification | Nice | Delivered | Partially tested | In-app credit notice and destination. | Grouping and remote push. | S11_* |
| R5-S12 | Organiser attendance and credit view | Must | Delivered | Partially tested | Club attendance and credit status. | 72h, offline, empty/session log, possible no-show. | S12_* |
| R5-S13 | Flag a suspicious attendee | Nice | Delivered | Partially tested | Club flag and Admin review/resolution. | 20% flag-rate alert and deadline; credited-flag edge. | S13_* |
| R5-S14 | Points value fixed at approval | Must | Delivered | Passed | Admin changed synthetic event 4 to 3, audit recorded, Student readback; Club change denied in Rules. | Start-time boundary cases. | S14_* |
| R5-S15 | Invalidate record and reverse points | Must | Partially delivered | Partially tested | Admin invalidation/reversal; original retained. | No-credit and appeal-close cases. | S15_* |
| R5-S16 | Credit and reversal history | Must | Delivered | Partially tested | Admin history/search and linked chain. | Full appeal-chain pagination. | S16_* |
| R5-S17 | Notifications disabled or failed | Must | Partially delivered | Partially tested | In-app unread fallback with OS notifications disabled. | Server retry/push, offline refresh, prompt and late reminder. | S17_* |

## Totals

| Priority | Stories | Delivered | Partially delivered | Not delivered | Some testing evidence |
|---|---:|---:|---:|---:|---:|
| Must-have | 13 | 8 | 5 | 0 | 13 |
| Nice-to-have | 4 | 3 | 1 | 0 | 4 |
| Total | 17 | 11 | 6 | 0 | 17 |

Some evidence per story is not full acceptance coverage. See TEST_REPORT.md.

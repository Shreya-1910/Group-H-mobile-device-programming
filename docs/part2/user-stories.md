# User Stories

A table to show what has been delivered and what has been skipped with justification.

| Story | Member | Title | Priority | Status | Notes |
| :---- | :---- | :---- | :---- | :---- | :---- |
| R1-S1 | Sanjanaah | Create an event draft | Must | Delivered | Strict validation, title and capacity limits |
| R1-S2 | Sanjanaah | Submit for approval | Must | Delivered | Confirmation dialog; offline save blocked |
| R1-S3 | Sanjanaah | Track approval status | Must | Delivered | Status labels on club My events |
| R1-S4 | Sanjanaah | Approve an event | Must | Delivered | Admin queue; audit entry written in the same transaction |
| R1-S5 | Sanjanaah | Reject an event | Must | Delivered | Reason required |
| R1-S6 | Sanjanaah | Editing locked after submission | Must | Delivered | Only drafts are editable |
| R1-S7 | Sanjanaah | Bypassing approval | Must | Delivered | Enforced by security rules |
| R1-S8 | Sanjanaah | Pending event never reviewed | Must | Delivered | Expires at the start time |
| R1-S9 | Sanjanaah | Cancel an approved event | Nice | Delivered | Reason required, shown to students |
| R1-S10 | Sanjanaah | Drafts kept offline | Nice | Skipped | Saving needs a connection; the form is kept on screen and the user is told. |
| R1-S11 | Sanjanaah | Reuse a rejected event | Nice | Delivered | Also for cancelled and expired events |
| R2-S1 | Sanjanaah | Browse events | Must | Delivered | |
| R2-S2 | Sanjanaah | Search and filter | Must | Delivered | Keyword, category, club date, points, availability |
| R2-S3 | Sanjanaah | View event details | Must | Delivered | |
| R2-S4 | Sanjanaah | Book a place | Must | Delivered | Transaction; closes 2h before start |
| R2-S5 | Sanjanaah | Event full (waitlist) | Must | Delivered | Automatic booking works; the promoted student sees it in My events |
| R2-S6 | Sanjanaah | Last place taken simultaneously | Must | Delivered | Transaction; “Just filled up” message |
| R2-S7 | Sanjanaah | Booking clash | Must | Delivered, with a gap | Keep or swap works, overlap is checked in the app only |
| R2-S8 | Sanjanaah | Cancel a booking | Must | Delivered | Place goes to the first on the waitlist |
| R2-S9 | Sanjanaah | Browsing offline | Must | Delivered | Firestore offline cache with banner |
| R2-S10 | Sanjanaah | Invalid booking via modified app | Must | Delivered | Capacity, cut-off and waitlist order enforced by rules |
| R2-S11 | Sanjanaah | Recommendations | Nice | Delivered | “For you” row |
| R2-S12 | Sanjanaah | Repeated no-shows | Nice | Skipped | Depends on attendance data from R3/R4 and an agreed penalty policy |
| R2-S13 | Sanjanaah | View booking numbers | Nice | Delivered | “Booked X of Y” and waitlist count |
| R3-S1 | Ziad | Start check-in | Must | Delivered | Show code and Hide code; each display recorded in the session log |
| R3-S2 | Ziad | Scan to check in | Must | Delivered | CameraX and ZXing; result shown within about 2 s when the club screen is open |
| R3-S3 | Ziad | Typing the code | Must | Delivered | 6-digit fallback; a wrong code can be retried, and 5 wrong codes lock entry for 60 s |
| R3-S4 | Ziad | Clear failure reasons | Must | Delivered | Specific message and next step for each reason (wrong or expired code, no booking, wrong phone) |
| R3-S5 | Ziad | Live attendance list | Must | Delivered | Counts for Verified, Pending, Needs review and Rejected, plus scans per code display |
| R3-S6 | Ziad | Mark present manually | Must | Delivered | Reason required; audit entry written in the same batch |
| R3-S7 | Ziad | Screenshot sent to an absent friend | Must | Delivered | Codes rotate every 15 s, valid for up to 30 s; offline codes must appear in the session log |
| R3-S8 | Ziad | Checking in outside the event time | Must | Delivered | Server-stamped time and signed window counter, not the phone clock |
| R3-S9 | Ziad | Forged code | Must | Delivered | HMAC with a per-event secret readable only by the owning club |
| R3-S10 | Ziad | Checking in for a friend | Must | Delivered | Check-in signed with the phone's Keystore key; a different phone is rejected |
| R3-S11 | Ziad | Check-in without a booking | Must | Delivered | Goes to Needs review with the reason "No booking"; the organiser decides |
| R3-S12 | Ziad | Faked location | Nice | Skipped | See justification below |
| R3-S13 | Ziad | Club marking absent friends present | Nice | Delivered, with a gap | Manual marks need a reason and are audit-logged; no automatic alert when a club marks many students by hand |
| R3-S14 | Ziad | Check-out | Nice | Skipped | See justification below |
| R4-S1 | Shreya | Offline check-in | Must | Delivered | Check-ins are signed and saved locally while offline, then synchronised when the connection returns. |
| R4-S2 | Shreya | Sync and status | Must | Delivered | Pending records sync automatically and display clear statuses such as Pending, Syncing, Verified, Needs review, Rejected or Couldn't sync. |
| R4-S3 | Shreya | Late sync of an on-time scan | Must | Delivered | The signed check-in time determines validity, so an on-time scan can still count when it synchronises later within the allowed deadline. |
| R4-S4 | Shreya | Edited or replayed records | Must | Delivered | Signed records are checked for tampering and duplicates; modified or replayed records are rejected and flagged for review. |
| R4-S10 | Sanjanaah | View bookings offline | Nice | Delivered | Student My events from the offline cache, soonest first |
| R4-S21 | Sanjanaah | “Can’t make it” only when online and before the cut-off | Must | Delivered | Own feature (smart reminders) |
| R4-S22 | Sanjanaah | Back-to-back events | Must | Delivered | Back-to-back events don’t clash. Check-in per event relies on Member 2’s QR codes |
| R4-S12 | Shuming | Biometric confirmation | Nice | Skipped | See justification below |
| R4-S13 | Shuming | Move to a new phone | Nice | Skipped | See justification below |
| R4-S20 | Shuming | Flag suspicious accounts | Nice | Delivered | Flagged after 3 or more rejected check-ins; an admin decides, the student is not blocked automatically |
| R5-S1 | Shreya | Total points on home screen | Must | Delivered | Displays the student's accumulated points on the home screen, including the total after reversals. |
| R5-S2 | Shreya | Points history | Must | Delivered | Displays points entries with their associated event, date, value and status. |
| R5-S3 | Shreya | When points will be added | Must | Delivered | Points remain pending until the event ends and are then credited after attendance verification and processing. |
| R5-S4 | Shreya | Points only for genuine attendance | Must | Delivered | Credits are generated for verified attendance after an approved event ends; duplicate credits are prevented. |
| R5-S5 | Shreya | Reversal of points | Must | Delivered | Reversal ledger entries preserve the original credit and reduce the student's total. |
| R5-S6 | Shreya | Appeals | Nice | Delivered | Students can appeal attendance decisions; appeals have a review status and admin decision process. |
| R5-S7 | Shreya | Points offline | Must | Delivered | Cached points and history are available offline, with a last-updated timestamp and offline indication. |
| R5-S8 | Shreya | Cancelled event | Must | Delivered | Cancelled events do not generate eligible points; pending points are handled accordingly. |
| R5-S9 | Shreya | Points cannot be changed directly | Must | Delivered | Direct client-side ledger modifications are prevented; authorised backend operations handle changes. |
| R5-S10 | Shreya | Progress and categories | Nice | Delivered | Points progress, levels, badges and category progress are displayed for the student. |
| R5-S11 | Shreya | Credit notification | Nice | Delivered | Students receive in-app notifications for credited points, with notification history and unread-state handling. |
| R5-S12 | Ziad | Attendance and credit status per event | Must | Delivered | Club sees counts, points each verified student earns, the 72-hour sync note and possible no-shows |
| R5-S14 | Shreya | Points value fixed at approval | Must | Delivered | Approved points can only be corrected through an authorised admin operation with a reason and audit record. |
| R5-S15 | Shreya | Invalidate record and reverse points | Must | Delivered | Admins can invalidate attendance records; the original credit remains in history, a reversal is created and the student is notified. |
| R5-S16 | Shreya | Credit and reversal history | Must | Delivered | Admin-side history supports reviewing credit and reversal records and their associated information. |
| R5-S17 | Shreya | Notifications disabled or failed | Must | Delivered | In-app notification list, unread indicators, read handling and server retry logic implemented. Permission-denied fallback and complete offline and delivery scenarios still need verification. |
| R6-S1 | Shuming | Student login | Must | Delivered | Firebase Auth; same message for wrong password and unknown email; lockout after 5 attempts |
| R6-S2 | Shuming | Club organiser login | Must | Delivered | Routed to club screens; account must be linked to a club |
| R6-S3 | Shuming | Password reset | Nice | Delivered | Reset email; same message for registered and unregistered emails |
| R6-S4 | Shuming | Student screens only | Must | Delivered | Role-based navigation; no club or admin screens for students |
| R6-S5 | Shuming | Club screens | Must | Delivered | Role-based navigation for club accounts |
| R6-S6 | Shuming | Student data privacy | Must | Delivered | Enforced by security rules; tested in the Rules Playground |
| R6-S7 | Shuming | Students cannot use club functions | Must | Delivered | Enforced by security rules, including the event secret |
| R6-S8 | Shuming | Organiser limited to own club | Must | Delivered | Enforced by security rules |
| R6-S9 | Shuming | Approvals and role changes only in the admin backend | Must | Delivered | Role changes and approvals are denied from the app |
| R6-S10 | Shuming | Registration always creates student accounts | Must | Delivered | Role field in the request is ignored |
| R6-S11 | Shuming | Disable an account | Must | Delivered | Disabled users are signed out and cannot log in; action audit-logged |
| R6-S12 | Shuming | Safe sign out | Must | Delivered | Local data cleared on logout; kept if check-ins are waiting to sync |
| R6-S13 | Shuming | One phone per account | Must | Delivered | A phone can be registered to one account only |
| R6-S14 | Shuming | App lock | Nice | Delivered | Fingerprint or PIN after 5 minutes away |
| R6-S15 | Shuming | Replace a club's organiser | Nice | Delivered | Old organiser loses access; change audit-logged |
| R6-S16 | Shuming | Create a student account with university email | Must | Delivered | Email verification and privacy consent |
| R6-S17 | Shuming | Study details to check the student is still enrolled | Must | Delivered | Expected end year calculated from start year and degree length |
| R6-S18 | Shuming | Flag and deactivate accounts of graduated students | Must | Delivered | Daily check; points and attendance history kept |
| R6-S19 | Shuming | Admin handling of flagged accounts | Must | Delivered | Flagged list with reason and due date |
| R6-S20 | Shuming | Audit log for access changes | Must | Delivered | Append-only; entry written together with the action |
| R6-S21 | Shuming | Admin backend | Must | Delivered | Backend operations with admin role check, reason required and audit entry |
| R6-S22 | Shuming | First-time device registration | Must | Delivered | Signing key in Android Keystore; only the public key is sent to the server |

## Skipped User Stories

- **R3-S12 (Nice-to-have)**  
  Justification: Location was planned only as a flag, never a block, because indoor GPS is unreliable and emulators report a fixed position. Rotating codes, device signing and the session log already stop remote check-ins, so we spent the time on the Must stories instead. The remaining risk (a code relayed live) is listed in Section 5 of the report.

- **R3-S14 (Nice-to-have)**  
  Justification: Check-out would double the scanning at the end of every event. Organisers can show the code again later in the event, and each display is recorded in the session log, which gives the same evidence that a student stayed.

- **R4-S12 (Nice-to-have)**  
  Justification: Offline check-ins are already signed with a key in the Android Keystore of the registered phone (R6-S22), and each account can use only one registered phone (R6-S13). Biometric confirmation would add one more check against someone using an unlocked phone, but it only reduces a weakness we already list in the security analysis. We spent the time on the Must stories that protect the whole system (rules, audit log, device registration).

- **R4-S13 (Nice-to-have)**  
  Justification: Moving to a new phone needs a safe way to retire the old key, handle unsynced check-ins on the old phone and limit repeated changes. One phone per account (R6-S13) is enforced, so a student who changes phone can still view bookings and points, and the s-CPD office can handle the change. We judged the full self-service flow too costly for a Nice-to-have story.

- **R1-S10 (Nice-to-have)**  
  Justification: We chose not to save drafts offline. A queued Firestore write could later be rejected by the security rules, and the draft would be lost without the club knowing. Doing it properly needs local storage and sync, which was too costly for a Nice-to-have story. Instead, the form keeps everything typed, the club is told that saving needs a connection, and Retry saves it once back online (R1-M1-04).

- **R2-S12 (Nice-to-have)**  
  Justification: A no-show is only final 72 hours after the event, once offline check-ins have synced (R4-S26), so penalising earlier would be unfair. The penalty rule itself was never defined and is the s-CPD office's decision. We focused on prevention instead: the 3-hour reminder's "Can't make it" button and automatic waitlist booking pass unwanted places on before the event. Bookings already record NO_SHOW, so the data is ready for this feature.

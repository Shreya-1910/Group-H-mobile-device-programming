# User Stories 

A table to show what has been delivered and what has been Skipped with justification. 

| Story | Member | Title | Priority | Status | Notes |
| :---- | :---- | :---- | :---- | :---- | :---- |
| R1-S1 | Sanjanaah | Create an event draft | Must | Delivered  | Strict validation, title and capacity limits |
| R1-S2 | Sanjanaah | Submit for approval | Must | Delivered  | Confirmation dialog; offline save blocked |
| R1-S3 | Sanjanaah | Track approval status | Must | Delivered  | Status labels on club My events  |
| R1-S4 | Sanjanaah | Approve an event | Must | Delivered  | Admin queue; audit entry written in the same transaction |
| R1-S5 | Sanjanaah  | Reject an event  | Must | Delivered  | Reason required  |
| R1-S6 | Sanjanaah | Editing locked after submission | Must | Delivered  | Only drafts are editable  |
| R1-S7 | Sanjanaah | Bypassing approval  | Must | Delivered | Enforced by security rules |
| R1-S8 | Sanjanaah | Pending event never reviewed | Must | Delivered | Expires at the start time  |
| R1-S9 | Sanjanaah | Cancel an approved event  | Nice  | Delivered | Reason required, shown to students |
| R1-S10 | Sanjanaah | Drafts kept offline  | Nice | Skipped | Saving needs a connection; the form is kept on screen and the user is told.  |
| R1-S11 | Sanjanaah | Reuse a rejected event  | Nice  | Delivered  | Also for cancelled and expired events  |
| R2-S1 | Sanjanaah | Browse events  | Must | Delivered |  |
| R2-S2 | Sanjanaah | Search and filter | Must | Delivered | Keyword, category, club date, points, availability |
| R2-S3 | Sanjanaah | View event details  | Must | Delivered |  |
| R2-S4 | Sanjanaah | Book a place  | Must | Delivered | Transaction; closes 2h before start |
| R2-S5 | Sanjanaah | Event full (waitlist) | Must | Delivered | Automatic booking works; the promoted student sees it in My events  |
| R2-S6 | Sanjanaah | Last place taken simultaneously  | Must | Delivered | Transaction; “Just filled up” message  |
| R2-S7 | Sanjanaah | Booking clash | Must | Delivered, with a gap | Keep or swap works, overlap is checked in the app only  |
| R2-S8 | Sanjanaah | Cancel a booking  | Must | Delivered | Place goes to the first on the waitlist  |
| R2-S9 | Sanjanaah | Browsing offline  | Must | Delivered | Firestore offline cache with banner  |
| R2-S10 | Sanjanaah | Invalid booking via modified app | Must | Delivered | Capacity, cut-off and waitlist order enforced by rules  |
| R2-S11 | Sanjanaah | Recommendations  | Nice | Delivered | “For you” row |
| R2-S12 | Sanjanaah | Repeated no-shows  | Nice | Skipped | Depends on attendance data from R3/R4 and an agreed penalty policy |
| R2-S13 | Sanjanaah | View booking numbers  | Nice | Delivered | “Booked X of Y” and waitlist count  |
| R4-S10 | Sanjanaah | View bookings offline  | Nice | Delivered | Student My events from the offline cache, soonest first |
| R4-S21 | Sanjanaah | “Can’t make it” only when online and before the cut-off | Must | Delivered | Own feature (smart reminders) |
| R4-S22 | Sanjanaah | Back-to-back events  | Must | Delivered | Back-to-back events don’t clash. Check-in per event relies on Member 2’s QR codes |

## Skipped User Stories: 
- **R1-S10 (Nice-to-have)**
Justification: We chose not to save drafts offline. A queued Firestore write could later be rejected by the security rules, and the draft would be lost without the club knowing. Doing it properly needs local storage and sync, which was too costly for a Nice-to-have story. Instead, the form keeps everything typed, the club is told that saving needs a connection, and Retry saves it once back online (R1-M1-04).
- **R2-S12 (Nice-to-have)**
Justification: A no-show is only final 72 hours after the event, once offline check-ins have synced (R4-S26), so penalising earlier would be unfair. The penalty rule itself was never defined and is the s-CPD office's decision. We focused on prevention instead: the 3-hour reminder's "Can't make it" button and automatic waitlist booking pass unwanted places on before the event. Bookings already record NO_SHOW, so the data is ready for this feature.

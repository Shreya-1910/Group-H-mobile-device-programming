Split: Robustness Testing and Report Structure 

|  | Member 1  | Member 2 | Member 3 | Member 4  |
| :---- | :---- | :---- | :---- | :---- |
| Area built  | R1 club events and approval, R2 marketplace and booking, Reminders (own feature) | R3 QR and attendance  | R4-R5 student events, points, offline  | R6 roles and auth, Firebase, admin queue, security rules |
| UI tests | Create Event, Event details (book, waitlist) | QR generate and check-in screens | Student My events, points screens | Login (exists), admin queue |
| README | Feature list for R1, R2, Reminders \+ demo tips | Feature list for R3 \+ camera/QR notes | Feature list for R4-R5 | Main owner: build and run, Firebase setup, test accounts, publishing rules, running tests, credits |
| Report  | Section 2 and 5 lead; R1/R2/Reminders parts of 3 and 6  | R3 parts of 3, 6 and 7  | R4/R5 parts of 3, 6 and 7; section 7 lead  | Section 4; rules testing in 6; section 1  |
| Final pass  | Assembles report, checks word count  | Proofreads | Checks evidence table is complete  | Tests README on a fresh clone  |

Things to settle:

- Member 4 runs the security-rules test table in the Rules Playground and saves screenshots（done）

**2\. Manual robustness testing** 

Everyone runs the same 6 checks on their own screens (Pixel 2 emulator, Android 12+) and logs results in one shared evidence table.

1. No network: Airplane mode on, try to load, save and book; then turn it off again.  
2. Rotation: rotate mid-form or with a dialog open; input must be kept.  
3. Invalid input: blank fields, letters in number fields, very long text, impossible dates (31/02).  
4. Double tap: tap Save, Book or Approve twice quickly; no duplicates.  
5. Leave and return: Home, open other apps, come back; back navigation mid-task.  
6. Wrong role or permission: student trying club/admin actions; notification or camera permission denied.

| Member | Screens to test |
| :---- | :---- |
| Member 1 | Create events (drafts, copy), club My events (cancel), Marketplace (search, filters), Event details (book, swap, waitlist, cancel), reminder notification and "Can't make it" |
| Member 2 | QR generate (club), QR scan/check-in (student), attendance list, camera permission denied, expired or wrong QR |
| Member 3 | Student My events (attendance states, waiting for sync), points history and totals, cached data shown offline after restart |
| Member 4 | Login/logout (wrong password, no network), role routing, admin approval queue (double approve/reject, two admins at once), audit log, Rules Playground denials |

Evidence table format

| ID | Screen | Check | Steps | Pass/Fail | Screenshot |
| :---- | :---- | :---- | :---- | :---- | :---- |
| R1-M1-01 | Create event | Invalid input | Enter 31/02/2027, tap Save |  | R1-M1-01.png |

R1- Requirement Analysis number 

M1- Member 1

01- screenshot number pic

Table of Contents



## 1. Introduction and Project Scope

### Introduction

s-CPD is an Android-based Student Co-Curricular Participation and Development application designed to support the management of university activities. It provides a centralised platform connecting students, club organisers and administrators, simplifying event management, participation tracking and points allocation. The application aims to improve the organisation and accessibility of activities and events by replacing fragmented manual processes with an integrated digital system. Students can discover and book events, manage their participation and monitor their accumulated points. Club organisers can create and manage events, handle bookings and record attendance, while administrators oversee event approvals and maintain system accountability.

### Delivered Scope

s-CPD is a mobile application for managing student development activities, event participation and verified points. The delivered system covers the six release areas defined in the coursework requirements.

R1 provides the event approval lifecycle. A club organiser can create a draft, submit it for review and track whether it is pending, approved, rejected, cancelled or expired. An administrator approves or rejects requests with a points value and a reason. Once submitted, event details are locked so that a club cannot quietly change the activity, capacity or points request while it is being reviewed. Approval decisions are recorded in an append-only audit trail.

R2 provides the student marketplace. Students can browse approved upcoming events, search and filter them by category, date, club, points and availability, view event details and book a place. Bookings update the event counter in the same Firestore transaction. Full events support a first-in-first-out waitlist. Cancellation can release a place or promote the first waiting student. The application also detects clashes and supports a swap flow where the user confirms the replacement booking.

R3 secures attendance. Clubs can display rotating QR or six-digit check-in codes. Students submit a signed check-in from a registered device. The server-side rules and repository validate the event, booking, code window, signature, device and duplicate state. Organisers can mark a student present manually with a reason. Check-ins that cannot be trusted immediately move to a review state instead of receiving points automatically.

R4 provides online and offline support. Check-ins are stored locally when the device is offline and are synchronised later. The application shows sync states, retries failed uploads, keeps bookings in the Room cache and displays an offline warning. The server uses the code counter and event window rather than trusting the phone clock. A 72-hour synchronisation deadline is used for late offline records and no-show processing.

R5 provides points and progress. A verified attendance record becomes eligible for points only after the event ends. Students can view their total, history, pending reasons, category totals and progress toward a configured points target. The ledger is append-only. Credits, corrections and reversals remain visible as separate records. Appeals can be submitted by students and resolved by administrators. In-app notifications provide a durable fallback when operating-system or remote push notifications are unavailable. R5 also includes suspicious attendance flags, approved-points correction, invalidation and audit history.

R6 provides authentication, role-based navigation, account status and administration. Firebase Authentication handles sign-in and session state. User documents define Student, Club and Admin roles. Firestore rules repeat the role and ownership checks at the backend. Admin actions such as approval, points correction, invalidation, appeal resolution and account actions are attributable and auditable.

The additional gamification feature presents event point badges, a points target, category progress and achievement medals such as First Step, Contributor and Well-Rounded where the configured account data and application build provide them. The feature is designed to make progress visible without allowing the presentation layer to become an independent points ledger.


The full list of user stories, including their implementation status and justifications for any omitted requirements, is provided in [user-stories.md](user-stories.md).



# **2.0 Technical Design and Implementation (\~ 450 words)**

The app follows the Model–View–ViewModel (MVVM) pattern recommended in Android's architecture guide, with a repository layer between the ViewModels and Firebase (Figure 1).

**View.** Every screen is a Jetpack Compose function that only draws state and forwards user actions. Screens hold no business logic, so the same rules apply however a screen is reached.

**ViewModel.** Each screen has one ViewModel that exposes a single immutable UI state through a `StateFlow` (for example `CreateEventUiState` or `EventDetailsUiState`). The screen collects it, so a rotation or theme change rebuilds the screen from the same state and typed input is never lost. Loading, error and offline cases are explicit states (a sealed `Loading`, `Loaded`, `Error` type) rather than flags scattered across the UI.

**Repository.** ViewModels depend on interfaces (`EventRepository`, `BookingRepository`, `AuthRepository`, `NetworkMonitor`), not on Firebase. `FirebaseEventRepository` and `FirebaseBookingRepository` implement them with Firestore; every booking change runs in a transaction so capacity and the waitlist stay consistent.

**Rules as plain Kotlin.** Business rules live in small objects with no Android code: `EventValidation` (form rules), `BookingRules` (2-hour cut-off, clash detection), `MarketplaceSearch`, `Recommender` and `ReminderRules`. They are unit-tested directly, and the ViewModel, the reminder worker and the screen all call the same function, so a rule changes in one place.

**Wiring.** `AppContainer` creates the repositories once, and `AppViewModelProvider.Factory` builds each ViewModel, passing navigation arguments such as an event ID through `SavedStateHandle`. Background work (the 3-hour reminder) uses WorkManager, so it survives the app being closed.

**Fakes in the main source set.** `FakeEventRepository`, `FakeBookingRepository`, `FakeAuthRepository` and `FakeNetworkMonitor` implement the same interfaces in memory. Keeping them in the main source set lets both unit tests and Compose UI tests use them, and lets us test offline and timeout cases that are hard to reproduce against a live server.

**Why it is easy to extend.** A new screen needs a ViewModel, one factory entry and a route; existing code is untouched. A new rule is one function in a rule object plus its tests. Replacing Firestore (for example with a REST backend) means writing new repository classes, without changing any ViewModel or screen. When we added the waitlist, booking swap and reminders after the first release, no existing screen had to be restructured.

*Figure 1: s-CPD architecture: Compose screens → ViewModels (StateFlow) → repository interfaces → Firebase or in-memory fakes.* \[Insert docs/scpd\_architecture\_diagram.png if it is up to date, or an updated version.\]

\[Cite: Android Developers, "Guide to app architecture", in References.\]

# **3.0 Key Features and Design Decisions (\~600 words) (each member 150 words)**  
\[R1 validation, drafts, copy; R2 transactions for book/swap/waitlist; R3 QR security; R4–R5 offline cache and points; Reminders with WorkManager. Explain why, and alternatives considered (no Cloud Functions on Spark plan, so transactions plus security rules)\]

**R1 – Event approval.** All form rules sit in `EventValidation`, so the same checks run on every save and are unit-tested. Dates are parsed strictly, so 31/02 is rejected rather than silently becoming 28/02, and capacity and points have upper limits. Events move Draft → Pending → Approved or Rejected; a rejected, cancelled or expired event can be copied into a new draft, keeping the original for the audit trail.

**R2 – Booking.** Booking, cancelling, swapping and the waitlist each run in one Firestore transaction, so two students can never take the last place. When someone cancels, the first student on the waitlist is booked in the same transaction. Without Cloud Functions on the free Spark plan, security rules enforce the same rules on the server.

**R5 – Points and progress** R5 uses an append-only Firestore points ledger so points cannot be silently overwritten or deleted. Students become eligible for points only after the event has ended and their attendance has been verified. Each credit records the event, student, points value, category, reason, actor and server timestamp. Deterministic document IDs prevent duplicate credits when processing is repeated. Corrections and reversals are stored as separate ledger entries, preserving the original history and audit trail. If attendance is invalidated, a linked reversal reduces the student’s net total while keeping the original credit visible. The Points screen displays total points, history, pending reasons, category progress, levels and badges. Pending entries explain whether the app is waiting for synchronisation, review, event completion or processing. Security rules prevent students or clubs from editing ledger entries or awarding themselves points. Appeals, suspicious-attendance flags, notifications and corrections are recorded with accountable actors and reasons.

**Own feature – Gamification and milestone badges.** The app turns verified participation into visible progress through levels, badges and category-based achievement tracking. Students can see their current total, progress toward the next level, completed categories and badges earned for milestones such as attending events, contributing consistently or reaching leadership-related targets. This gives students immediate feedback beyond a simple points number and encourages continued participation. The progress display updates when points are credited or reversed, so the level and badges always reflect the student’s current balance. Reversals can therefore reduce progress or remove a badge when the underlying attendance is invalidated. Gamification was chosen because it encourages engagement without changing the core points rules or giving students additional administrative privileges. A leaderboard was considered, but rejected because it could expose comparative student performance and create unnecessary privacy concerns.

**Own feature – Smart reminders.** WorkManager posts a reminder 3 hours before a booked event, with a "Can't make it" button that cancels the booking so the place goes to the waitlist.

# **4.0 Data Model and Security (\~ 350 words)**   
\[Firestore collections; security rules (role checks, existsAfter for the audit doc); privacy (next waitlisted student's booking not read)\]

# **5.0 Analysis of Challenges and Solutions (\~ 450 words)**   
\[Merge conflicts and duplicated work; transaction rule (all reads before writes); midnight test bug; Spark plan limits\]

**Parallel work and merge conflicts.** Four people worked on one codebase, and early merges conflicted in shared files such as `EventRepository`, its fake and the navigation graph. Twice, two members built the same feature independently, for example two admin approval queues. We moved to one branch per task, a pull request reviewed by another member before merging into `main`, and a rule of pulling `main` before starting new work. Duplicates were resolved by keeping one implementation and deleting the other, so the final app has a single approval queue.

**Consistency without a server.** The free Spark plan has no Cloud Functions, so the client has to keep capacity and the waitlist correct while many students book at once. We used Firestore transactions for every booking change. Firestore requires every read in a transaction to happen before any write, so cancelling and swapping first read the event, both bookings and the waitlist, check every condition, and only then write. A further constraint came from privacy: a student may not read another student's booking, so the waitlist promotion is designed never to read the next student's booking, only to create it. Security rules then repeat the checks on the server using `getAfter()`, so a modified app cannot overbook or self-approve.

**Rules bugs that the app hid.** After the rules were published, booking failed with only "Couldn't complete that". Logging the real exception showed `PERMISSION_DENIED`. Two causes were found: the app matched roles case-insensitively but the rules required an exact spelling, and the rule for cancelling with a waitlist rejected a valid promotion. Both were fixed in the rules, and the failure now logs the underlying error. The lesson was that client and server rules must be tested together, not separately.

**Time-dependent tests.** A unit test for copying an event passed during the day but failed at 23:51, because a 2-hour event starting late at night crosses midnight, which the same-day form rejects. The test now uses fixed times, and the same-day limit is recorded under Limitations.

**Testing on the emulator.** Repeatedly switching Airplane mode left the emulator's network in a half-connected state, so some failures were the emulator rather than the app. We repeated such tests after a Wi-Fi reset and cold boot, and did not record them as app failures.

\[Check with Member 4: the repo has a `functions` folder and points correction calls a Cloud Function. If the project was moved to the paid Blaze plan, change "no Cloud Functions" to explain which parts use them and why bookings still use transactions.\]

# **6.0 Testing and Validation (\~ 550 words) (ALL)**  
\[Unit test count 210+) and edge cases (31/02, capacity limits, cutoff, clashes); UI tests; manual robustness summary; rules tests; 1–2 screenshots as figures\]

**Member 1 (R1, R2, reminders).** About 145 of the project's unit tests cover these areas, including edge cases: impossible dates (31/02, 29/02 in a non-leap year, 25:00), capacity and title limits, back-to-back events that must not count as a clash, the last place being taken by someone else mid-booking, an event filling up during a swap (the old booking must be kept), and "Can't make it" tapped twice (cancels only once). The tests use in-memory fakes and an injected clock, so time-based rules such as the 2-hour cut-off are tested without waiting. 210 unit tests in total passed. 

Manual robustness testing used [X] checks on a Pixel 2 emulator (Android 17), covering invalid input, no network, rotation, double taps and the booking rules (Table X; full table in `docs/testing.md`). X of X passed after fixes. \[MIGHT ADD MORE\]. Testing found two real defects, both in the security rules (Section 5), which unit tests with fakes could not have caught. Figure X shows the form kept after a failed offline save.

# **7.0 Limitations and Future Work**

Despite implementing the core event management, booking, attendance and points functionalities, several limitations remain.

Firstly, events cannot currently extend across midnight. The system assumes that an event's start and end times fall on the same calendar day, limiting its suitability for overnight activities. Future development could introduce date-time based event scheduling to support multi-day and overnight events.

Secondly, booking clash detection is performed on the client side. Although this provides immediate feedback when students attempt to book overlapping events, it is less reliable against concurrent requests or attempts to bypass application-level validation. Moving clash validation to the backend would provide stronger consistency and prevent conflicting bookings across devices.

Thirdly, waitlist identifiers are visible in parts of the application. Exposing these identifiers provides unnecessary technical information to users and could create confusion. Future improvements should display clearer queue positions and status messages instead.

Finally, the project does not include a comprehensive automated test suite for Firestore security rules. Although manual testing was conducted using Club, Admin and Student accounts, manual checks cannot cover every possible permission scenario. Automated security rules tests using the Firebase Emulator Suite would provide more systematic verification of role-based access and unauthorised operations.

Future work should prioritise backend validation, improved event scheduling, clearer user-facing information and automated testing. Additional testing across different Android devices and network conditions would also improve reliability and confidence in the system.

# **8.0 Conclusion (\~ 100 words)**   
\[Short summary\] 

**References**   

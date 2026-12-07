Split: Robustness Testing and Report Structure 

|  | Member 1  | Member 2 | Member 3 | Member 4  |
| :---- | :---- | :---- | :---- | :---- |
| Area built  | R1 club events and approval, R2 marketplace and booking, Reminders (own feature) | R3 QR and attendance  | R4-R5 student events, points, offline  | R6 roles and auth, Firebase, admin queue, security rules |
| UI tests | Create Event, Event details (book, waitlist) | QR generate and check-in screens | Student My events, points screens | Login (exists), admin queue |
| README | Feature list for R1, R2, Reminders \+ demo tips | Feature list for R3 \+ camera/QR notes | Feature list for R4-R5 | Main owner: build and run, Firebase setup, test accounts, publishing rules, running tests, credits |
| Report  | Section 2 and 5 lead; R1/R2/Reminders parts of 3 and 6  | R3 parts of 3, 6 and 7  | R4/R5 parts of 3, 6 and 7; section 7 lead  | Section 4; rules testing in 6; section 1  |
| Final pass  | Assembles report, checks word count  | Proofreads | Checks evidence table is complete  | Tests README on a fresh clone  |

Things to settle:

- Pick one admin Queue and delete the unused one (Mark)  
- Member 4 runs the security-rules test table in the Rules Playground and saves screenshots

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

# **1.0 Introduction and delivered scope (\~ 300 words)**

\[What the app does; table of user stories delivered, partly delivered and cut (with reasons); who built what\]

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
| R2-S5 | Sanjanaah | Event full (waitlist) | Must | Delivered, with a gap | Automatic booking works; the promoted student sees it in My events  |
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

# **2.0 Architecture (\~ 450 words)**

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

# **3.0 Key features and design decisions (\~600 words) (each member 150 words)**  
\[R1 validation, drafts, copy; R2 transactions for book/swap/waitlist; R3 QR security; R4–R5 offline cache and points; Reminders with WorkManager. Explain why, and alternatives considered (no Cloud Functions on Spark plan, so transactions plus security rules)\]

**R1 – Event approval.** All form rules sit in `EventValidation`, so the same checks run on every save and are unit-tested. Dates are parsed strictly, so 31/02 is rejected rather than silently becoming 28/02, and capacity and points have upper limits. Events move Draft → Pending → Approved or Rejected; a rejected, cancelled or expired event can be copied into a new draft, keeping the original for the audit trail.

**R2 – Booking.** Booking, cancelling, swapping and the waitlist each run in one Firestore transaction, so two students can never take the last place. When someone cancels, the first student on the waitlist is booked in the same transaction. Without Cloud Functions on the free Spark plan, security rules enforce the same rules on the server.

**Own feature – Smart reminders.** WorkManager posts a reminder 3 hours before a booked event, with a "Can't make it" button that cancels the booking so the place goes to the waitlist.

# **4.0 Data model and security (\~ 350 words)**   
\[Firestore collections; security rules (role checks, existsAfter for the audit doc); privacy (next waitlisted student's booking not read)\]

# **5.0 Challenges and how we solved them (\~ 450 words)**   
\[Merge conflicts and duplicated work; transaction rule (all reads before writes); midnight test bug; Spark plan limits\]

**Parallel work and merge conflicts.** Four people worked on one codebase, and early merges conflicted in shared files such as `EventRepository`, its fake and the navigation graph. Twice, two members built the same feature independently, for example two admin approval queues. We moved to one branch per task, a pull request reviewed by another member before merging into `main`, and a rule of pulling `main` before starting new work. Duplicates were resolved by keeping one implementation and deleting the other, so the final app has a single approval queue.

**Consistency without a server.** The free Spark plan has no Cloud Functions, so the client has to keep capacity and the waitlist correct while many students book at once. We used Firestore transactions for every booking change. Firestore requires every read in a transaction to happen before any write, so cancelling and swapping first read the event, both bookings and the waitlist, check every condition, and only then write. A further constraint came from privacy: a student may not read another student's booking, so the waitlist promotion is designed never to read the next student's booking, only to create it. Security rules then repeat the checks on the server using `getAfter()`, so a modified app cannot overbook or self-approve.

**Rules bugs that the app hid.** After the rules were published, booking failed with only "Couldn't complete that". Logging the real exception showed `PERMISSION_DENIED`. Two causes were found: the app matched roles case-insensitively but the rules required an exact spelling, and the rule for cancelling with a waitlist rejected a valid promotion. Both were fixed in the rules, and the failure now logs the underlying error. The lesson was that client and server rules must be tested together, not separately.

**Time-dependent tests.** A unit test for copying an event passed during the day but failed at 23:51, because a 2-hour event starting late at night crosses midnight, which the same-day form rejects. The test now uses fixed times, and the same-day limit is recorded under Limitations.

**Testing on the emulator.** Repeatedly switching Airplane mode left the emulator's network in a half-connected state, so some failures were the emulator rather than the app. We repeated such tests after a Wi-Fi reset and cold boot, and did not record them as app failures.

\[Check with Member 4: the repo has a `functions` folder and points correction calls a Cloud Function. If the project was moved to the paid Blaze plan, change "no Cloud Functions" to explain which parts use them and why bookings still use transactions.\]

# **6.0 Testing and validation (\~ 550 words) (ALL)**  
\[Unit test count 199+) and edge cases (31/02, capacity limits, cutoff, clashes); UI tests; manual robustness summary; rules tests; 1–2 screenshots as figures\]

**Member 1 (R1, R2, reminders).** About 136 of the project's unit tests cover these areas, including edge cases: impossible dates (31/02, 29/02 in a non-leap year, 25:00), capacity and title limits, back-to-back events that must not count as a clash, the last place being taken by someone else mid-booking, an event filling up during a swap (the old booking must be kept), and "Can't make it" tapped twice (cancels only once). The tests use in-memory fakes and an injected clock, so time-based rules such as the 2-hour cut-off are tested without waiting.

Manual robustness testing used 14 checks on a Pixel 2 emulator (Android 12), covering invalid input, no network, rotation, double taps and the booking rules (Table X; full table in `docs/testing.md`). 14 of 14 passed after fixes. \[MIGHT ADD MORE\]. Testing found two real defects, both in the security rules (Section 5), which unit tests with fakes could not have caught. Figure X shows the form kept after a failed offline save.

# **7.0 Limitations and future work (\~ 250 words)**   
\[Events can't cross midnight; clash checking client-side only; waitlist IDs visible; no automated rules tests; what we'd do next\]

# **8.0 Conclusion (\~ 100 words)**   
\[Short summary\] 

**References**   

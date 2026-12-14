<!--
FINAL DRAFT STRUCTURE
- Comments like this one are hidden on GitHub. Search for "TODO" to find everything still to fill in.
- Logo: save the UNM logo (from the university's brand resources or Moodle) as docs/part2/images/unm-logo.png
- Before submitting: delete every TODO comment, check every link and figure on GitHub, and check the word count.
- Word budget (body, excluding cover, contents, diagram code and references): see the reply; leave about 700 words for: R3 and R4 in 2.3 (about 150 each), 2.4 with R6 (about 300), conclusion (about 100).
-->

<p align="center">
  <img src="images/unm-logo.png" alt="University of Nottingham Malaysia" width="260">
</p>

<h1 align="center">s-CPD: Student Co-Curricular Participation and Development</h1>

<p align="center">
  <b>COMP3040 Mobile Device Programming</b><br>
  Coursework Part 2: Implementation Report<br>
  Autumn 2026/2027<br><br>
  <b>Group H</b><br>
  Sanjanaah Chandra Sekaran (20617662) <br>
  Ziad Ahmed Kamel Elsayed Ragheb Elsebai (20610050) <br>
  Shreyasree Rajanmuthaiya (20595218) <br>
  Shuming Zhang (20705228) <br><br>
</p>

---

## Table of Contents

1. [Introduction and Delivered Scope](#1-introduction-and-delivered-scope)
   1. [Introduction](#11-introduction)
   2. [Delivered Scope](#12-delivered-scope)
2. [Technical Design and Implementation](#2-technical-design-and-implementation)
   1. [Architecture](#21-architecture)
   2. [Key Modules](#22-key-modules)
   3. [Key Features and Design Decisions](#23-key-features-and-design-decisions)
   4. [Data Model and Security](#24-data-model-and-security)
3. [Analysis of Challenges and Solutions](#3-analysis-of-challenges-and-solutions)
4. [Testing and Validation](#4-testing-and-validation)
   1. [Testing Strategy](#41-testing-strategy)
   2. [Unit and Integration Tests](#42-unit-and-integration-tests)
   3. [UI Tests](#43-ui-tests)
   4. [Manual Robustness Testing](#44-manual-robustness-testing)
   5. [Security Rules Testing](#45-security-rules-testing)
   6. [Validation with Users](#46-validation-with-users)
5. [Limitations and Future Work](#5-limitations-and-future-work)
6. [Conclusion](#6-conclusion)
7. [References](#7-references)

---

## 1. Introduction and Delivered Scope

### 1.1 Introduction

s-CPD is an Android app for university co-curricular activities. Students discover and book events, check in and track their points; club organisers create events and record attendance; administrators approve events and keep the system accountable. Every booking, check-in and point can be traced.

### 1.2 Delivered Scope

R1–R6 work end to end for students, clubs and administrators, together with both own features. Table 1 summarises delivery; every story, with notes and the reasons for anything skipped, is in [user-stories.md](user-stories.md).

<!-- TODO: fill in the [?] cells. Story totals come from research.md. user-stories.md does not yet list R3, most of R4, or R5-S12 and R5-S13: add them there too. -->

| Area | Owner | Stories (Must / Nice) | Delivered | Partly | Skipped | Main gap or note |
|---|---|---|---|---|---|---|
| R1 Event approval | Sanjanaah | 11 (8 / 3) | 10 | 0 | 1 | R1-S10 offline drafts (Nice) |
| R2 Marketplace and booking | Sanjanaah | 13 (10 / 3) | 11 | 1 | 1 | R2-S7 overlap checked in the app only; R2-S12 no-shows (Nice) |
| R3 Secure attendance | Ziad | 14 (11 / 3) | 11 | 1 | 2 | R3-S12 location and R3-S14 check-out skipped (Nice); R3-S13 partly |
| R4 Online and offline | Ziad & Shreya | 26 (20 / 6) | [24] | [0] | [2] | R4-S12, S13 skipped (Nice) |
| R5 Points and progress | Shreya | 17 (13 / 4) | 17 | 0 | 0 | |
| R6 Roles and access | Shuming | 22 (19 / 3) | 22 | 0 | 0 | |
| Own feature: Smart reminders | Member 1 | in R4-S21, R2-S5 | Yes | | | 3-hour reminder, "Can't make it", waitlist notification |
| Own feature: Gamification | Shreya | in R5 | Yes | | | [?] |
| **Total** | | **103 (81 / 22)** | **[?]** | **[?]** | **[?]** | |

*Table 1: Delivered scope by requirement.*

**Own features.** *Smart reminders* notify a student 3 hours before a booked event, with a "Can't make it" button that releases the place to the waitlist. *Gamification* shows point badges, a points target, category progress and achievement medals, without becoming a separate points ledger.

---

## 2. Technical Design and Implementation

### 2.1 Architecture

The app follows the Model–View–ViewModel (MVVM) pattern recommended in Android's architecture guide (Android Developers, 2026), with a repository layer between the ViewModels and Firebase (Figure 1).

```mermaid
flowchart TB
    subgraph UI["View: Jetpack Compose screens"]
        S1["Student: Marketplace, Event details,<br/>My events, Check-in, Points"]
        S2["Club: Create event, My events,<br/>Show code, Attendance"]
        S3["Admin: Approval queue,<br/>Accounts, Audit log"]
    end
    subgraph VM["ViewModel: one per screen, UI state as StateFlow"]
        V1["EventDetailsViewModel, CreateEventViewModel,<br/>MarketplaceViewModel, StudentCheckInViewModel, ..."]
    end
    subgraph RULES["Rules: plain Kotlin, unit-tested"]
        R1["EventValidation, BookingRules,<br/>MarketplaceSearch, Recommender,<br/>ReminderRules, WaitlistPlaceRules,<br/>CheckInVerifier"]
    end
    subgraph REPO["Repository interfaces"]
        I1["EventRepository, BookingRepository,<br/>AuthRepository, AttendanceRepository,<br/>PointsRepository, NetworkMonitor"]
    end
    subgraph IMPL["Implementations"]
        F1["Firebase*Repository<br/>(transactions)"]
        L1["Room database<br/>(offline check-ins)"]
        K1["Android Keystore<br/>(check-in signing key)"]
        FK["Fake*Repository<br/>(in memory, for tests)"]
    end
    subgraph BG["Background work: WorkManager"]
        W1["ReminderWorker,<br/>WaitlistPlaceWorker,<br/>CheckInSyncWorker"]
    end
    subgraph FB["Firebase"]
        A1["Authentication"]
        D1["Cloud Firestore<br/>+ security rules"]
        CF["Cloud Functions<br/>(points, appeals, notifications)"]
    end
    UI -- "user actions" --> VM
    VM -- "StateFlow&lt;UiState&gt;" --> UI
    VM --> RULES
    VM --> REPO
    BG --> REPO
    REPO -. "implemented by" .-> IMPL
    F1 --> A1
    F1 --> D1
    F1 --> CF
    L1 -. "synced by CheckInSyncWorker" .-> D1
```

*Figure 1: s-CPD architecture. Screens only draw state; ViewModels depend on repository interfaces, so Firebase can be replaced by in-memory fakes in tests.*

**View.** Every screen is a Jetpack Compose function that only draws state and forwards user actions; there is no business logic in the UI.

**ViewModel.** Each screen has one ViewModel exposing a single immutable UI state through a `StateFlow`, so a rotation rebuilds the screen from the same state and typed input is never lost. Loading, error and offline cases are explicit sealed states.

**Repository.** ViewModels depend on interfaces such as `EventRepository` and `BookingRepository`, not on Firebase, so tests swap in in-memory fakes.

**Rules as plain Kotlin.** Business rules live in small objects with no Android code (for example `EventValidation`, `BookingRules`, `ReminderRules`), unit-tested directly and shared by ViewModels and background workers, so a rule changes in one place.

**Wiring and background work.** `AppContainer` creates the repositories once, and `AppViewModelProvider.Factory` builds each ViewModel. Reminders, waitlist notifications and check-in sync use WorkManager, so they survive the app being closed.

**Why MVVM.** MVP needs more manual lifecycle handling, and MVI adds complexity this project did not need. MVVM with interfaces made the app easy to extend: a new screen needs a ViewModel, one factory entry and a route. When the waitlist, swap and reminders were added after the first release, no existing screen had to be restructured.

### 2.2 Key Modules

| Package | Responsibility | Main classes |
|---|---|---|
| `ui` | Compose screens per role, navigation | `RoleHomes`, `AppNavHost`, `EventDetailsScreen` |
| `viewmodel` | Screen state and pure rule objects | `CreateEventViewModel`, `BookingRules`, `Recommender` |
| `data.repository` | Firebase access and in-memory fakes | `FirebaseBookingRepository`, `FakeBookingRepository` |
| `data.attendance`, `data.qr` | Check-in codes, signing and verification | `CheckInSigner`, `CheckInVerifier`, `CheckInQrGenerator` |
| `data.local` | Room database for offline check-ins and sync | `AppDatabase`, `CheckInDao`, `CheckInSyncWorker` |
| `reminders` | Reminders, "Can't make it", waitlist notifications | `ReminderRules`, `CantMakeItHandler`, `WaitlistPlaceWorker` |

*Table 2: Key modules.*

### 2.3 Key Features and Design Decisions

**R1 – Event approval (Member 1).** All form rules sit in `EventValidation`, so the same checks run on every save and are unit-tested. Dates are parsed strictly, so 31/02 is rejected rather than silently becoming 28/02, and capacity and points have upper limits. A rejected, cancelled or expired event can be copied into a new draft, keeping the original for the audit trail.

**R2 – Booking (Member 1).** Booking, cancelling, swapping and the waitlist each run in one Firestore transaction, so two students can never take the last place. When someone cancels, the first student waiting is booked in the same transaction (Figure 2). We chose client transactions over Cloud Functions for bookings: a transaction is atomic, fails cleanly offline and has no cold-start delay, while security rules re-check every write.

**R3 – Secure attendance (Member 2).** The club phone shows a QR code and a six-digit fallback code that change every 15 seconds. Both are an HMAC of a per-event secret that only the owning club can read, so a screenshot sent to an absent friend stops working within about 30 seconds. Each check-in is signed with a private key kept in the student's Android Keystore, and the public key is registered once, which ties the record to one student and one phone. As the Spark plan has no Cloud Functions, the club phone verifies every Pending check-in (code, server-stamped time window, booking, signature and duplicates) and saves Verified, Rejected or Needs review together with an append-only audit entry. Firestore rules stop students setting their own status. We chose QR over NFC or Bluetooth because every phone has a camera, no extra hardware is needed, and the typed code still works on emulators and phones whose camera cannot scan.

**R4 – Offline attendance ** The app uses Room to save attendance records locally when the student has no network, so the scan is not lost if the connection drops or the app closes. Records are signed with the device’s Android Keystore key and placed in a sync queue with a clear status such as Pending, Syncing, Verified, Needs review, Rejected or Couldn’t sync. When connectivity returns, synchronisation retries automatically with backoff, and deterministic record IDs prevent duplicate uploads. The server checks the signed code counter and event window rather than trusting the student’s phone clock, and offline records must arrive within 72 hours of the event ending. Edited records, invalid signatures, duplicate scans and records that do not match the club’s session log are rejected or sent for review. We chose Room and background synchronisation because they preserve records through network loss and app restarts without requiring continuous connectivity. A fully online-only design was rejected because it would unfairly prevent attendance at venues with weak or unreliable signal.

**R5 – Points and Progress.** Points use an append-only Firestore ledger, so they cannot be silently overwritten or deleted. A student becomes eligible only when the event has ended and attendance is verified, and a deterministic document ID stops the same attendance creating two credits. Corrections and reversals are separate entries: if an administrator changes an event from four to eight points, the original credit stays visible and an adjustment records the old value, new value and reason. The Points screen shows the balance, history, pending reasons and category progress. 

**R6 – Roles and access (Member 4).** See Section 2.4.

**Own feature – Smart reminders (Member 1).** WorkManager posts a reminder 3 hours before a booked event, with a "Can't make it" button that cancels the booking so the place goes to the waitlist. The student who receives that place is told by a local notification: immediately if the app is open, within 15 minutes if it is closed.
**Own feature – Gamification** Students earn progress only from credited points linked to verified attendance. The Points screen displays the student’s total, level, progress toward the configured points target, category breakdown and milestone badges. Badges are awarded for achievements such as attending verified events, reaching points milestones and earning points across multiple categories. If attendance is later invalidated, the reversal reduces the student’s total and recalculates their level, progress and badges. Students cannot award themselves points because credits are created only through authorised backend processing and protected by Firestore security rules.

### 2.4 Data Model and Security

<!-- TODO Member 4: about 300 words, including R6 (roles, device registration, disabling accounts). Firestore collections (users, events, bookings, auditLog, checkIns, pointsEntries, ...), the role helpers in the rules, existsAfter for the audit entry, and privacy. Add the data model figure (docs/data model.png) if it is up to date. --> 
The application enforces strict data isolation and role-based access control across its Firestore database structure and security rules. Data is organized into structured collections: `users` (private profile, study details, role, and account status), `publicProfiles` (display name for attendee lists), `deviceClaims` and `deviceKeys` (hardware device binding), `events` (lifecycle and capacity), `bookings` (student reservations and waitlists), `checkIns` (check-in scans and review queue), `attendanceFlags` (suspicious attendance alerts), `pointsEntries` (append-only points ledger), `appeals` (rejection and reversal appeals), `auditLog` / `audit_logs` (immutable system audit logs), and `notifications` (in-app alert delivery).

Security rules enforce backend authorization using declarative helper functions: `signedIn()`, `uid()`, `isStudent()`, `isClub()`, `isAdmin()`, `ownsClub()`, and `ownsEvent()`. Under Requirement 6 (R6), roles (`STUDENT`, `CLUB`, `ADMIN`) dictate accessible surfaces. Client-side attempts to alter assigned roles during registration are ignored, as registration forcibly assigns `STUDENT`. Club accounts are created exclusively by administrators. For device registration, signing keys are generated inside the hardware-backed Android Keystore; only the public key and device ID are transmitted to `deviceKeys` and `deviceClaims`, ensuring private keys never leave the phone. Account deactivation sets `accountStatus` to `DEACTIVATED`, revokes session access, and automatically cancels active event bookings while retaining audit history.

To guarantee accountability without Cloud Functions, critical operations employ the transactional `existsAfter()` pattern. Business state updates (e.g. event decisions, points credits, attendance invalidations, and appeal resolutions) require a corresponding, attributable audit entry in `auditLog` or `audit_logs` within the same atomic transaction. Rules verify `existsAfter(docPath('audit_logs', ...))` to ensure no state change occurs without an immutable log entry containing the actor's UID, action, target, and justification.

Privacy is preserved by strictly separating private profiles from `publicProfiles`. Club organizers view attendee names without accessing private study or contact details. Cross-student booking reads are prohibited; waitlist promotions create bookings without inspecting other students' records. Finally, explicitly accepted PDPA consent flags and restricted collection access ensure full compliance with privacy requirements.

Figure 2 shows how the client transaction and the security rules work together when a student cancels a booking on an event with a waitlist.

```mermaid
sequenceDiagram
    actor A as Student A
    participant VM as EventDetailsViewModel
    participant Repo as FirebaseBookingRepository
    participant FS as Firestore + security rules
    participant B as Student B's phone

    A->>VM: Tap "Cancel booking" and confirm
    VM->>Repo: cancel(eventId)
    Note over Repo,FS: One transaction: all reads before any write
    Repo->>FS: Read event (capacity, waitlist)
    Repo->>FS: Read A's booking
    Repo->>Repo: Check A is still CONFIRMED
    Note over Repo: B's booking is never read (privacy)
    Repo->>FS: Write A's booking = CANCELLED
    Repo->>FS: Create B's booking = CONFIRMED, fromWaitlist
    Repo->>FS: Remove B from the waitlist (bookedCount unchanged)
    FS->>FS: Rules check every write with getAfter(),<br/>including the 2-hour cut-off
    alt All three writes allowed
        FS-->>Repo: Commit
        Repo-->>VM: Success
        VM-->>A: "Booking cancelled. Your place has been released."
        FS-->>B: Bookings listener sees the new booking
        B->>B: WaitlistPlaceChecker posts "You got a place!"<br/>(within 15 min if the app is closed)
    else Any write refused, or offline
        FS-->>Repo: PERMISSION_DENIED or error
        Repo-->>VM: Nothing changed
        VM-->>A: Error message, booking kept
    end
```

*Figure 2: Cancelling a booking on an event with a waitlist. The three writes succeed or fail together, so a place is never lost or given twice, and the rules check the result even if the app has been modified.*

---

## 3. Analysis of Challenges and Solutions

**Parallel work and merge conflicts.** Early merges conflicted in shared files such as `EventRepository` and the navigation graph, and twice two members built the same feature independently, for example two admin approval queues. We moved to one branch per task, pull requests reviewed by another member, and pulling `main` before new work; duplicates were resolved by keeping one implementation.

**Keeping bookings consistent.** Many students can book the last place at once, so every booking change runs in a Firestore transaction. Firestore requires all reads before any write, so cancelling and swapping first read the event, the student's booking and the waitlist, check every condition, then write. Privacy added a constraint: a student may not read another student's booking, so the waitlist promotion creates the next student's booking without reading it. Security rules repeat the checks on the server with `getAfter()`, so a modified app cannot overbook.

**Rules bugs that the app hid.** After the rules were published, booking failed with only "Couldn't complete that". Logging the real exception showed `PERMISSION_DENIED`, with two causes: the app matched roles case-insensitively but the rules required an exact spelling, and the waitlist-promotion rule rejected a valid cancel. Both were fixed, failures now log the underlying error, and the lesson was to test client code and server rules together.

**Testing pitfalls.** A unit test for copying an event passed during the day but failed at 23:51, because a 2-hour event starting late at night crosses midnight, which the same-day form rejects; the test now uses fixed times. On the emulator, repeatedly switching Airplane mode left the network half-connected, so such tests were repeated after a Wi-Fi reset rather than recorded as app failures.

**Real-time Stream Termination and Logout Crash Resilience.** 
The Admin Console maintains live Firestore snapshot listeners (`getAuditLogs()`) using Kotlin `callbackFlow`. When an administrator signed out, active background listeners immediately received `PERMISSION_DENIED` errors due to revoked authentication credentials. Initially, listeners invoked `close(error)` on failure, propagating unhandled `FirebaseFirestoreException` instances to `Dispatchers.Main` and causing fatal application crashes during logout transitions. We refactored error handling across all repository snapshot listeners to emit cached or empty state before closing flows gracefully (`if (error != null) { trySend(...); close(); return@addSnapshotListener }`). This eliminated uncaught main-thread exceptions, ensuring seamless, crash-free user sign-out while maintaining robust real-time data synchronization during active sessions.

**Check-ins stuck on Pending.** After the rules were tightened, every check-in stayed Pending. One rule rejected a newly added field, and the club's audit entry could only be written once per check-in, which blocked a second attempt after a wrong code. We now write one audit entry per attempt and retest the full flow on two emulators after each rules change.

<!-- TODO Members 3-4: room for one short challenge each (about 50 words), e.g. offline sync. -->

---

## 4. Testing and Validation

### 4.1 Testing Strategy

We tested at five levels: unit tests of pure rules, integration tests of ViewModels with fakes, instrumented UI and database tests, manual robustness checks, and a usability study, plus the security rules separately.

### 4.2 Unit and Integration Tests

All 247 local tests pass. Rule objects are tested directly (unit), and ViewModels with fake repositories (integration); an injected clock tests time-based rules such as the 2-hour cut-off without waiting.


| Area | Example test files | Tests |
|---|---|---|
| R1 events and approval | `CreateEventViewModelTest`, `CopyEventTest` | 58 |
| R2 marketplace and booking | `BookingSwapTest`, `WaitlistandCancelTest` | 66 |
| Smart reminders | `RemindersTest`, `WaitlistPlaceTest` | 21 |
| R3 attendance | `CheckInVerifierTest`, `CheckInSignerTest` | 49 |
| R4 offline and sync | `OfflineCheckInTest` | 13 |
| R5 points and gamification | `PointsLedgerCalculatorTest`, `GamificationTest` | 23|
| R6 roles and admin | `LoginViewModelTest`, `ApprovalQueueViewModelTest` | 15 |
| Shared test fakes | `FakeEventRepositoryEvent` | 2 |
| **Total** | | **247** |

*Table 3: Unit and integration tests by area.*

Edge cases include impossible dates (31/02, 25:00), capacity limits, back-to-back events that must not clash, the last place taken mid-booking, an event filling up during a swap, and "Can't make it" tapped twice.

### 4.3 UI Tests

14 instrumented tests run on the emulator. 3 Compose UI tests check the login screen (button disabled until both fields are filled, errors shown), and 11 Room tests check the offline check-in database, including duplicate rejection and retry after a failed upload. All tests passed. Other screens were tested manually (Section 4.4).


### 4.4 Manual Robustness Testing

Each member ran six kinds of check on their own screens on a Pixel 2 emulator (Android 12): no network, rotation, invalid input, double taps, leaving and returning, and wrong role or permission. Results and screenshots are in [testing.md](testing/testing.md).

| Member | Area | Checks | Passed |
|---|---|---|---|
| Member 1 | R1, R2, reminders | 15 | 15 |
| Member 2 | R3 | 10 | 10 |
| Member 3 | R5, gamification | 14 | 14 |
| Member 4 | R6, admin | 10 | 10 |

*Table 4: Manual robustness checks.*

Testing found two real defects, both in the security rules (Section 3), which unit tests with fakes could not have caught.

<img src="testing/images/RB-M1-04.png" alt="Event form kept after a failed offline save" width="220">

*Figure 3: The event form keeps everything typed after a failed offline save (RB-M1-04).*

### 4.5 Security Rules Testing

18 rule cases were tested in the Firebase Rules Playground, each as a pair: a request that must be denied and a valid control that must be allowed, to show the rules block the right requests rather than everything. All 18 passed ([rules test table](part2Firestore%20Security%20Rules%20Test.md)).

<!-- TODO Member 4: expand if you want (about 60 more words). Case 7's control says "Admin / Club adds an audit log entry": since the rules fix, only an admin can, so update that row. -->

### 4.6 Validation with Users

Five students who had not used s-CPD completed three tasks on a Pixel 2 emulator while thinking aloud, then answered the System Usability Scale (SUS) questionnaire anonymously (Brooke, 1996). Targets come from our Part 1 usability requirements.

| Measure | Target | Result | Met |
|---|---|---|---|
| T1 Book an event: completed, median time | ≤ 60 s | 5/5, 35 s (30–38 s) | Yes |
| T2 Cancel the booking: completed, median time | ≤ 60 s | 5/5, 27 s (23–36 s) | Yes |
| T3 Create and submit an event: completed, median time | ≤ 3 min | 5/5, 92 s (62–106 s) | Yes |
| Mean SUS score | ≥ 68 (average) | 96 (92.5–100) | Yes |

*Table 5: Usability results.*

Every participant met every target. The main issue was **finding things**: four of five hesitated when moving between sections or finding a club's events, and one found filling the event form slow. We therefore plan clearer navigation from the home screen and a filter by club as in the Part 1 design. The sample was small, participants were classmates, which likely inflated the SUS scores, and they used a mouse instead of touch.

---

## 5. Limitations and Future Work

**Events cannot cross midnight.** An event must start and end on the same day. Future work: separate start and end dates.

**Clash detection runs in the app only.** Security rules cannot search a student's other bookings, so a modified app could book two overlapping events. This only affects that student's own schedule: capacity, the cut-off and waitlist order are still enforced on the server. Future work: a server-side check.

**Waitlist IDs are readable.** Any signed-in user can read an event document, including the student IDs on its waitlist; the app never shows them, but a modified app could. Future work: a restricted waitlist collection.

**Waitlist notifications can be delayed.** The server's booking notification only reacts to updated bookings, and a promotion usually creates a new one, so the app itself notifies the student: within about 15 minutes if it is closed. Future work: trigger the server notification on new bookings too.

**No automated security rules tests.** The rules were tested manually; automated tests with the Firebase Emulator Suite would cover more cases.

**Limited UI automation and user sample.** Only the login screen has automated UI tests, and five classmates on an emulator is a small, friendly sample. Future work: Compose tests for the booking flow, and user testing on real phones.

**Gamification limitation.** The student’s progress target is configurable, but the level thresholds and badge requirements are currently fixed in the application code. Administrators cannot yet create, edit or configure new levels and badges from the database.

**Attendance cannot prove who holds the phone.** A code relayed live within 30 seconds, or a friend carrying the student's unlocked phone, can still pass, and check-ins stay Pending until the club's check-in screen is open. Future work: verification in Cloud Functions and the optional fingerprint check (R4-S12).

<!-- TODO Members 3-4: room for one short limitation each. -->
**Future work.** The audit log currently records the actor ID and action, but it does not always display the associated student’s name and other human-readable details. Future work would improve the audit-log interface by resolving actor and target IDs to display names, student IDs and event names while retaining the immutable IDs for traceability. This would make reviews faster for administrators without weakening privacy or audit integrity. Additional future work includes deploying and monitoring all Cloud Functions in production, expanding automated Firestore rules tests, and making gamification levels and badge requirements configurable by administrators rather than fixed in application code.

---

## 6. Conclusion

<!-- TODO: about 100 words, written last. Suggested points: all six requirements delivered (X of 103 stories); bookings, attendance and points kept consistent by transactions and server rules; 210 passing tests plus manual and user testing; the main gaps and next steps. -->

---

## 7. References

<!-- TODO: Harvard style, alphabetical. Add libraries (e.g. ZXing, CameraX, MPAndroidChart) and any tutorials used. Check the access dates. -->

Android Developers (2026) *Guide to app architecture*. Available at: https://developer.android.com/topic/architecture 

Brooke, J. (1996) 'SUS: A quick and dirty usability scale', in Jordan, P.W., Thomas, B., Weerdmeester, B.A. and McClelland, I.L. (eds) *Usability Evaluation in Industry*. London: Taylor & Francis, pp. 189–194.

Firebase (2026) *Transactions and batched writes*. Available at: https://firebase.google.com/docs/firestore/manage-data/transactions 

Firebase (2026) *Get started with Cloud Firestore Security Rules*. Available at: https://firebase.google.com/docs/firestore/security/get-started 

---

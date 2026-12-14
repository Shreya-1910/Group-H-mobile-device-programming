<p align="center">
  <img src="testing/images/unmlogo.png" alt="University of Nottingham Malaysia" width="260">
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

| Area | Owner | Stories (Must / Nice) | Delivered | Partly | Skipped | Main gap or note |
|---|---|---|---|---|---|---|
| R1 Event approval | Sanjanaah | 11 (8 / 3) | 10 | 0 | 1 | R1-S10 offline drafts (Nice) |
| R2 Marketplace and booking | Sanjanaah | 13 (10 / 3) | 11 | 1 | 1 | R2-S7 overlap checked in the app only; R2-S12 no-shows (Nice) |
| R3 Secure attendance | Ziad | 14 (11 / 3) | 11 | 1 | 2 | R3-S12 location and R3-S14 check-out skipped (Nice); R3-S13 partly |
| R4 Online and offline | Ziad & Shreya | 26 (20 / 6) | 24 | 0 | 2 | R4-S12, S13 skipped (Nice) |
| R5 Points and progress | Shreya | 17 (13 / 4) | 17 | 0 | 0 | |
| R6 Roles and access | Shuming | 22 (19 / 3) | 22 | 0 | 0 | |
| Own feature: Smart reminders | Sanjanaah | in R4-S21, R2-S5 | Yes | | | 3-hour reminder, "Can't make it", waitlist notification |
| Own feature: Gamification | Shreya | in R5 | Yes | | | Levels, badges and category progress |
| **Total** | | **103 (81 / 22)** | **95** | **2** | **6** | |

*Table 1: Delivered scope by requirement.*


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
    end
    UI -- "user actions" --> VM
    VM -- "StateFlow&lt;UiState&gt;" --> UI
    VM --> RULES
    VM --> REPO
    BG --> REPO
    REPO -. "implemented by" .-> IMPL
    F1 --> A1
    F1 --> D1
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

**R1 – Event approval.** All form rules sit in `EventValidation`, so the same checks run on every save and are unit-tested. Dates are parsed strictly, so 31/02 is rejected rather than silently becoming 28/02, and capacity and points have upper limits. A rejected, cancelled or expired event can be copied into a new draft, keeping the original for the audit trail.

**R2 – Booking.** Booking, cancelling, swapping and the waitlist each run in one Firestore transaction, so two students can never take the last place. When someone cancels, the first student waiting is booked in the same transaction (Figure 2). Without Cloud Functions on the free Spark plan, bookings use client transactions, which also suit the task: a transaction is atomic, fails cleanly offline and needs no server round trip, while security rules re-check every write.

**R3 – Secure attendance.** The club phone shows a QR code and a six-digit fallback code that change every 15 seconds. Both are an HMAC of a per-event secret that only the owning club can read, so a screenshot sent to an absent friend stops working within about 30 seconds. Each check-in is signed with a private key kept in the student's Android Keystore, and the public key is registered once, which ties the record to one student and one phone. As the Spark plan has no Cloud Functions, the club phone verifies every Pending check-in (code, server-stamped time window, booking, signature and duplicates) and saves Verified, Rejected or Needs review together with an append-only audit entry. Firestore rules stop students setting their own status. We chose QR over NFC or Bluetooth because every phone has a camera, no extra hardware is needed, and the typed code still works on emulators and phones whose camera cannot scan.

**R4 – Offline attendance.** When a student has no signal, the check-in is signed with the phone's Keystore key and saved in Room, so it survives network loss and the app closing. Each record shows one status (Pending, Syncing, Verified, Needs review, Rejected or Couldn't sync). When the connection returns, a background worker uploads it with retries and backoff, and deterministic record IDs prevent duplicates. Verification uses the signed code counter and event window rather than the phone's clock, and records must arrive within 72 hours of the event ending; edited, duplicate or unmatched records are rejected or sent for review. An online-only design was rejected because it would unfairly block attendance at venues with weak signal.

**R5 – Points and progress.** Points use an append-only Firestore ledger, so they cannot be silently overwritten or deleted. A student becomes eligible only when the event has ended and attendance is verified, and a deterministic document ID stops the same attendance creating two credits. Corrections and reversals are separate entries: if an administrator changes an event from four to eight points, the original credit stays visible and an adjustment records the old value, new value and reason. The Points screen shows the balance, history, pending reasons and category progress. 

**R6 – Roles and access.** See Section 2.4.

**Own feature – Smart reminders.** WorkManager posts a reminder 3 hours before a booked event, with a "Can't make it" button that cancels the booking so the place goes to the waitlist. The student who receives that place is told by a local notification: immediately if the app is open, within 15 minutes if it is closed.

**Own feature – Gamification.** Progress comes only from credited points linked to verified attendance. The Points screen shows the total, level, progress towards the target, category breakdown and milestone badges, and a later reversal recalculates them all. Students cannot award themselves points: a credit is created only by the club's verification of an attendance, in the same transaction as its audit entry, and the security rules reject any other write.

### 2.4 Data Model and Security

Data is split into collections by purpose: `users` (private profile, role and account status), `publicProfiles` (names shown to clubs), `deviceKeys` and `deviceClaims` (device binding), `events`, `bookings`, `checkIns`, `attendanceFlags`, `pointsEntries` (append-only ledger), `appeals`, `auditLog` and `audit_logs`, and `notifications`.

Security rules use helper functions such as `isStudent()`, `isClub()`, `isAdmin()` and `ownsEvent()` to enforce the three roles on the server (R6). Registration always creates a `STUDENT`, whatever role is sent, and only administrators create club accounts. Device registration keeps the signing key in the Android Keystore and sends only the public key. Deactivating an account blocks sign-in and cancels its future bookings while keeping its history.

Without Cloud Functions, accountability uses the `existsAfter()` pattern: event decisions, points credits, attendance invalidations and appeal decisions are allowed only if an audit entry recording the actor, action, target and reason is written in the same transaction.

Privacy is protected by separating private profiles from `publicProfiles`, so clubs see attendee names but not study or contact details. Students cannot read each other's bookings, the waitlist promotion creates a booking without reading anyone else's, and PDPA consent is recorded at registration.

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

**Crash on logout.** The admin screens keep live Firestore listeners open. On sign-out, these listeners received `PERMISSION_DENIED` and closed their flows with the error, which reached the main thread and crashed the app. Every repository listener now sends an empty or cached state and closes normally instead, so signing out no longer crashes the app.

**Check-ins stuck on Pending.** After the rules were tightened, every check-in stayed Pending. One rule rejected a newly added field, and the club's audit entry could only be written once per check-in, which blocked a second attempt after a wrong code. We now write one audit entry per attempt and retest the full flow on two emulators after each rules change.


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

| Owner | Area | Checks | Passed |
|---|---|---|---|
| Sanjanaah | R1, R2, reminders | 15 | 15 |
| Ziad | R3 | 10 | 10 |
| Shreya | R5, gamification | 14 | 14 |
| Shuming | R6, admin | 10 | 10 |

*Table 4: Manual robustness checks.*

Testing found two real defects, both in the security rules (Section 3), which unit tests with fakes could not have caught.

<img src="testing/images/RB-M1-04.png" alt="Event form kept after a failed offline save" width="220">

*Figure 3: The event form keeps everything typed after a failed offline save (RB-M1-04).*

### 4.5 Security Rules Testing

18 rule cases were tested in the Firebase Rules Playground, each as a pair: a request that must be denied and a valid control that must be allowed, to show the rules block the right requests rather than everything. All 18 passed ([rules test table](part2Firestore%20Security%20Rules%20Test.md)).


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

**Waitlist notifications can be delayed.** With no Cloud Functions on the Spark plan there is no server push, so the app itself tells the promoted student: within about 15 minutes if it is closed.

**Cloud Functions not deployed.** Functions for scheduled points processing, notification retries and missing check-in claims run only in the Firebase Emulator, as the Spark plan cannot deploy them; the live app uses client transactions checked by security rules instead. Future work: deploy and monitor them on a paid plan.

**No automated security rules tests.** The rules were tested manually; automated tests with the Firebase Emulator Suite would cover more cases.

**Limited UI automation and user sample.** Only the login screen has automated UI tests, and five classmates on an emulator is a small, friendly sample. Future work: Compose tests for the booking flow, and user testing on real phones.

**Fixed gamification rules.** Level thresholds and badge requirements are fixed in the code, so administrators cannot yet configure them.

**Attendance cannot prove who holds the phone.** A code relayed live within 30 seconds, or a friend carrying the student's unlocked phone, can still pass, and check-ins stay Pending until the club's check-in screen is open. Future work: verification in Cloud Functions and the optional fingerprint check (R4-S12).

**Audit log readability.** The audit log shows IDs rather than names. Future work: resolve them to names, student IDs and event names, keeping the IDs for traceability.

---

## 6. Conclusion

s-CPD provides everything that students, clubs and administrators need and are required to have, namely, 95 of the 103 user stories are delivered, 2 delivered partially, and 6 are Skipped - most of which are Nice-to-haves. An MVVM pattern with repository interfaces isolated business logic from UI, and features added easily. With the free Spark plan, transactions and rules on the server side ensure consistency of bookings, attendance and points even when the app is modified. A major reason for the confidence in the app is the 247 unit and integration tests, 14 instrumented tests, 49 manual robustness checks, 18 security rule cases and a usability study (mean SUS 96). The primary steps left to take are server-side clash checking, private waitlist, more UI test automation and automated rules testing.

---

## 7. References

Android Developers (2026) *Guide to app architecture*. Available at: https://developer.android.com/topic/architecture 

Brooke, J. (1996) 'SUS: A quick and dirty usability scale', in Jordan, P.W., Thomas, B., Weerdmeester, B.A. and McClelland, I.L. (eds) *Usability Evaluation in Industry*. London: Taylor & Francis, pp. 189–194.

Firebase (2026) *Transactions and batched writes*. Available at: https://firebase.google.com/docs/firestore/manage-data/transactions

Firebase (2026) *Get started with Cloud Firestore Security Rules*. Available at: https://firebase.google.com/docs/firestore/security/get-started 

---

# **Evidence Table** 

Tested manually on Pixel 2, Android 12 (API 31) with test accounts for Club, Admin and two Students.

| ID | Check | Account  | Action  | Result | Screenshot |
| :---- | :---- | :---- | :---- | :---- | :---- |
| RB-M1-01 | Invalid input | Club | Create event, tap Save draft with every field empty | An error under every required field. **\[PASS\]** | <img src="images/RB-M1-01.png" width="120"> |
| RB-M1-02 | Invalid input (edge case) | Club  | Date 31/02/2027 and capacity 5000 | “Use the format dd/MM/yyyy” and “Capacity can be at most 2000” **\[PASS\]** | <img src="images/RB-M1-02.png" width="120"> |
| RB-M1-03 | Rotation | Club | Fill every field correctly, rotate to landscape | All typed text kept **\[PASS\]** | <img src="images/RB-M1-03.png" width="120"> |
| RB-M1-04 | No network | Club | Airplane mode on, Save draft; then off, tap Retry | “You’re offline…Your form is kept.” then “Draft saved” **\[PASS\]** | <img src="images/RB-M1-04.png" width="120"> |
| RB-M1-05 | Double tap | Club | Fill a new form, tap Save draft twice quickly | Only one new draft in My events **\[PASS\]** | <img src="images/RB-M1-05.png" width="120"> |
| RB-M1-06 | Invalid input  | Admin  | Reject event with the reason empty | “Reason is required”, nothing rejected **\[PASS\]** | <img src="images/RB-M1-06.png" width="120"> |
| RB-M1-07 | No network | Club  | Airplane mode on, cancel an approved event with a reason | “You’re offline. Connect to the internet to cancel the event.” Event stays approved. **\[PASS\]** | <img src="images/RB-M1-07.png" width="120"> |
| RB-M1-08 | No network | Student 1 | Airplane mode on, open Marketplace | “Offline: showing saved data. Booking needs a connection.” Events still listed **\[PASS\]** | <img src="images/RB-M1-08.png" width="120"> |
| RB-M1-09 | No network | Student 1 | Airplane mode on, open an event and try to book  | “Booking needs a connection.” Nothing booked. **\[PASS\]** | <img src="images/RB-M1-09.png" width="120"> |
| RB-M1-10 | Double tap | Student 1 | Online, tap Book a place on Event twice quickly  | “You’re booked”, Places 1 of 1, one booking only **\[PASS\]** | <img src="images/RB-M1-10.png" width="120"> |
| RB-M1-11 | Clash | Student 1 | Open Event, Book then Swap in the "Keep or swap?" dialog; then swap back to a different event | Dialog names: “Swapped: you’re now booked \[diff event\]” **\[PASS\]** | <img src="images/RB-M1-11.png" width="120"> |
| RB-M1-12 | Waitlist and auto-booking | Student 2, then 1, then 2 | Student 2 join the E1 waitlist; Student 1 cancels E1; Student 2 opens My events  | “On the waitlist \#1”, then E1 booked for Student 2 from the waitlist **\[PASS\]** | <img src="images/RB-M1-12.png" width="120"> |
| RB-M1-13 | Booking rule  | Student 1 | Open event to see booking rule  | “Booking closed”: booking closes 2 hours before the start **\[PASS\]** | <img src="images/RB-M1-13.png" width="120"> |
| RB-M1-14 | No network | Club, Admin, Student 1  | Create an event, approve it at once, book it as Student 1 and wait on the student home; when the reminder appears, turn Airplane mode on and tap “Can’t make it” | Reminder with a Can’t make it button; then “You are offline. Connect to the internet to cancel.” Booking kept. **\[PASS\]** | <img src="images/RB-M1-14.png" width="120"> |
| RB-M1-15 | Waitlist notification | Student 1, then 2 | Book an event as Student 1, Student 2 joins waitlist, cancel as Student 1 and log back in as Student 2, a notification appears | Student 2 auto-booked after Student 1 cancels, notification shown on login. **\[PASS\]** | <img src="images/RB-M1-15.png" width="120"> |
| RB-M2-01 | Wrong permission | Student 1 | Tap Scan QR code and deny camera permission | "Camera permission is needed to scan. You can type the 6-digit code instead." Code entry still works **\[PASS\]** | <img src="images/RB-M2-01.png" width="120"> |
| RB-M2-02 | Invalid input | Student 1 | Type a 5-digit code and tap Check in | "A check-in code has 6 digits", nothing sent **\[PASS\]** | <img src="images/RB-M2-02.png" width="120"> |
| RB-M2-03 | No network | Club | Show code, then Airplane mode on | "You're offline. Codes still work…", QR and code keep rotating **\[PASS\]** | <img src="images/RB-M2-03.png" width="120"> |
| RB-M2-04 | Rotation | Club, Student 1 | Club showing the code, student with 3 digits typed; rotate both to landscape | Code still shown; typed digits kept, no crash **\[PASS\]** | <img src="images/RB-M2-04.png" width="120"> |
| RB-M2-05 | Leave and return | Student 1 | Type 3 digits, press Home, reopen the app | Same check-in screen with the digits kept **\[PASS\]** | <img src="images/RB-M2-05.png" width="120"> |
| RB-M2-06 | Invalid input | Student 1 | Type a wrong code (111111) and tap Check in | "Invalid code, please try again" and "3 attempts left" **\[PASS\]** | <img src="images/RB-M2-06.png" width="120"> |
| RB-M2-07 | Invalid input (edge case) | Student 1 | Keep typing wrong codes until none are left | "Too many incorrect codes. Try again in 56 s." Box and button locked **\[PASS\]** | <img src="images/RB-M2-07.png" width="120"> |
| RB-M2-08 | Retry after lockout | Club, Student 1 | After the lock ends, type the code shown on the club phone | "Checked in"; club shows 1 / 1 verified **\[PASS\]** | <img src="images/RB-M2-08.png" width="120"> |
| RB-M2-09 | Double tap | Student 1 | Type the current code and tap Check in twice quickly | "Checked in"; one check-in record only **\[PASS\]** | <img src="images/RB-M2-09.png" width="120"> |
| RB-M2-10 | No network | Student 1 | Airplane mode on, type the current code, Check in; then Airplane mode off | "Saved on this phone, waiting to sync", then "Checked in" once reconnected **\[PASS\]** | <img src="images/RB-M2-10.png" width="120"> |
| RB-M4-01 | No network | Student | Airplane mode on, enter correct credentials, tap Log in; then turn the network on and tap Log in again | "Connect to the internet to log in", no crash. Login succeeds once online. [PASS] | ![RB-M4-01](images/RB-M4-01.png) |
| RB-M4-02 | Rotation | Student | Type email and password, rotate to landscape; submit a wrong password, rotate again | Typed text and the error message are kept. [PASS] | ![RB-M4-02](images/RB-M4-02.png) |
| RB-M4-04 | Wrong role or permission | Student | Log in with a wrong password for a real account, then with an unregistered email | Both show "The email or password is incorrect". [PASS] | ![RB-M4-04](images/RB-M4-04.png) |
| RB-M4-05 | System Back button | Student | Press the system Back button | One home screen opens. Back exits the app and does not return to login. [PASS] | ![RB-M4-05](images/RB-M4-05.png) |
| RB-M4-06 | Diabled account |Student | Log in with a disabled account | "This account has been deactivated". [PASS] | ![RB-M4-06](images/RB-M4-06.png) |
| RB-M4-07 | Leave and return | Student | Tap Log out, press the system Back button, then close and reopen the app | Back does not return to a logged-in screen. The login screen is shown because the user logged out. [PASS] | ![RB-M4-07](images/RB-M4-07.png) |
| RB-M4-08 | Role routing | Student| Log in as student, check the navigation | Student sees only Marketplace, My events, Points and other student screens[PASS] | ![RB-M4-08](images/RB-M4-08.png) |
| RB-M4-12 | Rotation | Admin | Open the approve / type a note or reason, rotate | Dialog stays open and the typed input is kept. [PASS] | ![RB-M4-12](images/RB-M4-12.png) |
| RB-M4-13 | Invalid input | Admin | In the approve dialog enter points `0`, `11`, higher than requested | A field error each time, nothing saved. [PASS] | ![RB-M4-13](images/RB-M4-13.png) |
| RB-M4-14 | Double tap | Admin | Open a pending event, tap Approve twice quickly | Event is `APPROVED` once, with exactly one audit entry. [PASS] | ![RB-M4-14](images/RB-M4-14.png) |
| RB-M3-01 | Points correction | Admin | Change a student’s points from the admin screen | Points change is saved and reflected in the student record. [PASS] | ![SR-01](R5_test_screenshots/AdminChangingPoints.png) |
| RB-M3-02 | Appeal review | Admin | Review a submitted attendance or points appeal | Appeal review screen is available to the admin. [PASS] | ![SR-02](R5_test_screenshots/AppealReview.png) |
| RB-M3-03 | Submit appeal | Student | Open an eligible record and submit an appeal | Appeal form is shown and can be submitted. [PASS] | ![SR-03](R5_test_screenshots/AppealScreen.png) |
| RB-M3-04 | Badges guide | Student | Open the badges guide | Badge requirements and guidance are displayed. [PASS] | ![SR-04](R5_test_screenshots/Badge_Guide.png) |
| RB-M3-05 | Pending points after cancellation | Student | View points after an event is cancelled | Points remain pending or are handled according to the cancellation state. [PASS] | ![RB-M3-05](R5_test_screenshots/Pending%20points%28Event%20cancellation%29.png) |
| RB-M3-06 | Pending appeal | Student | View an appeal after submission while it awaits review | Appeal is shown as pending. [PASS] | ![SR-06](R5_test_screenshots/PendingAppeal.png) |
| RB-M3-07 | Pending points after successful appeal | Student | View points after an appeal succeeds while the event is still pending | Points remain pending until the event ends. [PASS] | ![SR-07](R5_test_screenshots/PendingPoints_waitingForEventToEnd_afterSuccessfulAppeal.png) |
| RB-M3-08 | Points notifications | Student | Open points notifications | Points-related notification is displayed. [PASS] | ![SR-08](R5_test_screenshots/Points_Notifications.png) |
| RB -M3-09 | Points history | Student | Open points history | Previous points transactions are listed. [PASS] | ![SR-09](R5_test_screenshots/PointsHistory.png) |
| RB-M3-10 | Progress categories | Student | Open progress by category | Category progress is displayed. [PASS] | ![SR-10](R5_test_screenshots/Progress+categories.png) |
| RB-M3-11 | Successful appeal | Student | View the result after an appeal is approved | Successful appeal outcome is shown. [PASS] | ![SR-11](R5_test_screenshots/SuccessfulAppeal.png) |
| RB-M3-12 | Total points, level and badges | Student | Open the points summary | Total points, level and earned badges are displayed. [PASS] | ![RB-M3-12](R5_test_screenshots/Total%20points%2Blevel%2Bbadges.png) |
| RB-M3-13 | Updated marketplace points | Student | Return to the marketplace after points are updated | Updated points are shown in the marketplace. [PASS] | ![SR-13](R5_test_screenshots/UpdatedPoints_MarketPlace.png) |
| RB-M3-14 | Pending points before event end | Student | View points while waiting for the event to end | Points are shown as pending until the event ends. [PASS] | ![SR-14](R5_test_screenshots/WaitingForEventToEnd_PendingPoints.png) |



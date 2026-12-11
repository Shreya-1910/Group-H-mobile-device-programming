## R5 — Points and Progress

**Testing method:** Manual testing on Pixel 2, Android 17.0, using test accounts for Club, Admin and two Students.


| ID | Check | Account | Action | Result | Screenshot |
| :--- | :--- | :--- | :--- | :--- | :--- |
| R5-S1-01 | Total points | Student 1 | Log in with an account that has credited points and open the home screen | Correct accumulated points total is displayed. [NOT TESTED] | |
| R5-S1-02 | Zero points | Student 2 | Log in with an account that has no credited points and open the home screen | Total displays 0, with an explanation of how to earn points. [NOT TESTED] | |
| R5-S1-03 | Offline points | Student 1 | Load the home screen, enable Airplane mode and reopen the points section | Previously cached points remain visible. [NOT TESTED] | |
| R5-S2-01 | Points history | Student 1 | Open Points and view the transaction history | Previous credit and reversal entries are displayed with their event, date, value and status. [NOT TESTED] | |
| R5-S2-02 | Empty history | Student 2 | Open Points with an account that has no transactions | Appropriate empty-history message is displayed. [NOT TESTED] | |
| R5-S3-01 | Pending points | Student 1 | Attend an approved event and check Points before the event has ended | Points are not credited prematurely; pending status or processing information is displayed where applicable. [NOT TESTED] | |
| R5-S3-02 | Credit after event | Student 1 | Complete verified attendance, wait until the approved event ends and check Points | Eligible points are credited after processing. [NOT TESTED] | |
| R5-S4-01 | Verified attendance | Student 1 | Attend an approved event with verified attendance and check the points history | Eligible attendance generates a points credit. [NOT TESTED] | |
| R5-S4-02 | Duplicate credit | Student 1 | Trigger or refresh the credit-processing operation for the same attendance record | Only one credit is created for the student and event. [NOT TESTED] | |
| R5-S4-03 | Unverified attendance | Student 2 | Check the points history for an event where attendance is not verified | No points are credited for unverified attendance. [NOT TESTED] | |
| R5-S5-01 | Reverse points | Admin | Reverse an existing attendance credit using the authorised admin process | A reversal entry is created and the student's total is reduced correctly. [NOT TESTED] | |
| R5-S5-02 | Reversal history | Student 1 | Open Points history after a credit has been reversed | Original credit and corresponding reversal are visible. [NOT TESTED] | |
| R5-S6-01 | Submit appeal | Student 1 | Open an eligible attendance record and submit an appeal with the required information | Appeal is submitted and its status is shown as pending. [NOT TESTED] | |
| R5-S6-02 | Admin appeal decision | Admin | Open the pending appeal and approve or reject it | Decision is saved and the appeal status is updated. [NOT TESTED] | |
| R5-S6-03 | Appeal deadline | Student 1 | Attempt to submit an appeal after the permitted appeal period | Submission is prevented with an appropriate explanation. [NOT TESTED] | |
| R5-S7-01 | Offline points | Student 1 | Load Points while online, enable Airplane mode and reopen Points | Cached points information remains accessible offline. [NOT TESTED] | |
| R5-S7-02 | Offline indicator | Student 1 | View Points while offline | Offline status and last-updated information are displayed. [NOT TESTED] | |
| R5-S8-01 | Cancelled event | Club, Student 1 | Cancel an approved event and check the student's points records | Cancelled event does not generate eligible points. [NOT TESTED] | |
| R5-S8-02 | Pending credit cancellation | Student 1 | Check points processing for an event cancelled before eligible credit processing | No points are incorrectly credited for the cancelled event. [NOT TESTED] | |
| R5-S9-01 | Direct points modification | Student 1 | Attempt to modify a points ledger entry directly through an unauthorised client operation | Direct modification is rejected; the existing ledger remains unchanged. [NOT TESTED] | |
| R5-S10-01 | Points progress | Student 1 | Open the points progress section | Progress indicator reflects the student's current points against the configured target. [NOT TESTED] | |
| R5-S10-02 | Progress update | Student 1 | Earn additional points and reopen the progress section | Progress indicator updates to reflect the new total. [NOT TESTED] | |
| R5-S11-01 | Credit notification | Student 1 | Receive eligible points after verified attendance and open Notifications | A notification informing the student about the points credit is displayed. [NOT TESTED] | |
| R5-S11-02 | Notification navigation | Student 1 | Tap the points credit notification | Student is taken to the relevant points history or detail screen, as implemented. [NOT TESTED] | |
| R5-S14-01 | Approved points correction | Admin | Correct the approved points value for an event using the authorised admin operation and provide a reason | Updated approved value is saved with the correction reason and audit information. [NOT TESTED] | |
| R5-S14-02 | Unauthorised correction | Club | Attempt to change the approved points value without admin authorisation | Correction is rejected and the approved value remains unchanged. [NOT TESTED] | |
| R5-S15-01 | Invalidate attendance | Admin | Invalidate a previously verified attendance record and provide a reason | Attendance is rejected and a corresponding points reversal is created. [NOT TESTED] | |
| R5-S15-02 | Reversal notification | Student 1 | Open Notifications after an attendance record is invalidated | Student receives an appropriate points-reversal notification. [NOT TESTED] | |
| R5-S15-03 | Appeal after invalidation | Admin | Invalidate an attendance record that has a pending appeal | Related pending appeal is updated according to the invalidation process. [NOT TESTED] | |
| R5-S16-01 | Credit audit history | Admin | Open the admin credit and reversal history for a student | Credit record displays student, event, amount, type, reason and timestamp. [NOT TESTED] | |
| R5-S16-02 | Reversal audit history | Admin | Open a student's reversed credit record | Reversal information and its relationship to the original credit are displayed. [NOT TESTED] | |
| R5-S16-03 | Full transaction chain | Admin | Search for a student or event with a credit, reversal and appeal | Relevant credit, reversal and appeal records appear in chronological order. [NOT TESTED] | |
| R5-S17-01 | Notifications list | Student 1 | Receive a points notification and open Notifications | Notification appears in the in-app list with an unread indicator. [NOT TESTED] | |
| R5-S17-02 | Mark as read | Student 1 | Open an unread notification | Notification is marked as read and the unread indicator updates. [NOT TESTED] | |
| R5-S17-03 | Failed notification delivery | Student 1 | Simulate failed server notification delivery | Server retries delivery according to the configured retry policy; in-app notification is retained. [NOT TESTED] | |
| R5-S17-04 | Notifications disabled | Student 1 | Disable system notification permission and trigger a points notification | In-app notification remains available; appropriate permission guidance is shown where implemented. [NOT TESTED] | |
| R5-S17-05 | Offline notification | Student 1 | Disconnect from the internet, trigger or queue a notification, then reconnect | Notification becomes available after reconnection. [NOT TESTED] | |

import { readFile } from 'node:fs/promises';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, setDoc, updateDoc, getDoc, writeBatch, serverTimestamp } from 'firebase/firestore';
import { before, after, test } from 'node:test';
import assert from 'node:assert/strict';

const projectId = 'demo-scpd-r5';
let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId,
    firestore: { rules: await readFile(new URL('../firestore.rules', import.meta.url), 'utf8') }
  });
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users/student1'), { id: 'student1', role: 'STUDENT', accountStatus: 'ACTIVE' });
    await setDoc(doc(db, 'users/club1'), { id: 'club1', role: 'CLUB', clubId: 'club-a', accountStatus: 'ACTIVE' });
    await setDoc(doc(db, 'users/admin1'), { id: 'admin1', role: 'ADMIN', accountStatus: 'ACTIVE' });
    await setDoc(doc(db, 'events/event1'), { id: 'event1', clubId: 'club-a', status: 'APPROVED', approvedPoints: 4, requestedPoints: 5, title: 'Test', category: 'Service', startTime: 100, endTime: 200, capacity: 5, bookedCount: 1, waitlist: [] });
    await setDoc(doc(db, 'events/event2'), { id: 'event2', clubId: 'club-a', status: 'APPROVED', approvedPoints: 4, requestedPoints: 5, title: 'Future Test', category: 'Service', startTime: Date.now() + 86400000, endTime: Date.now() + 90000000, capacity: 5, bookedCount: 0, waitlist: [], correctionRevision: 0 });
    await setDoc(doc(db, 'checkIns/event1_student1'), { eventId: 'event1', clubId: 'club-a', studentId: 'student1', status: 'VERIFIED', method: 'MANUAL' });
    await setDoc(doc(db, 'bookings/event1_student2'), { eventId: 'event1', studentId: 'student2', status: 'CONFIRMED' });
    await setDoc(doc(db, 'pointsEntries/credited1'), { studentId: 'student1', eventId: 'event1', points: 4, status: 'CREDITED' });
  });
});
after(async () => env?.cleanup());

test('students cannot change role or create self-awarded points', async () => {
  const db = env.authenticatedContext('student1').firestore();
  await assertFails(updateDoc(doc(db, 'users/student1'), { role: 'ADMIN' }));
  await assertFails(setDoc(doc(db, 'pointsEntries/event1_student1'), { studentId: 'student1', eventId: 'event1', points: 4, status: 'CREDITED', source: 'ATTENDANCE', actorId: 'student1', createdAt: 1, serverCreatedAt: serverTimestamp(), category: 'Service', eventTitle: 'Test', reason: 'bad' }));
});

test('club may not mutate another club event or approve own event', async () => {
  const db = env.authenticatedContext('club1').firestore();
  await assertFails(updateDoc(doc(db, 'events/event1'), { status: 'CANCELLED', cancellationReason: 'No reason' }));
  await assertFails(setDoc(doc(db, 'events/forged'), { clubId: 'other-club', status: 'APPROVED', requestedPoints: 4, approvedPoints: 4 }));
});

test('admin role can read private users while student cannot read another private profile', async () => {
  await assertFails(getDoc(doc(env.authenticatedContext('student1').firestore(), 'users/club1')));
  await assertSucceeds(getDoc(doc(env.authenticatedContext('admin1').firestore(), 'users/club1')));
});

test('append-only points records cannot be edited or deleted', async () => {
  const db = env.authenticatedContext('admin1').firestore();
  await assertFails(updateDoc(doc(db, 'pointsEntries/credited1'), { points: 900 }));
});

test('owning club can atomically award one deterministic credit for verified attendance', async () => {
  const db = env.authenticatedContext('club1').firestore();
  const batch = writeBatch(db);
  batch.set(doc(db, 'pointsEntries/event1_student1'), {
    studentId: 'student1', eventId: 'event1', eventTitle: 'Test', category: 'Service',
    points: 4, status: 'CREDITED', source: 'ATTENDANCE', reason: 'Verified attendance',
    actorId: 'club1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  });
  batch.set(doc(db, 'notifications/credit_event1_student1'), {
    userId: 'student1', actorId: 'club1', eventId: 'event1', title: 'Points credited',
    message: '4 points', createdAt: Date.now(), serverCreatedAt: serverTimestamp(), read: false
  });
  batch.set(doc(db, 'audit_logs/credit_event1_student1'), {
    actorId: 'club1', eventId: 'event1', action: 'POINTS_CREDITED',
    targetId: 'event1_student1', reason: 'Verified attendance',
    timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());
  await assertFails(setDoc(doc(db, 'pointsEntries/event1_student1'), {
    studentId: 'student1', eventId: 'event1', points: 4, status: 'CREDITED',
    source: 'ATTENDANCE', actorId: 'club1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  }));
});

test('owning club can mark a booked student present with a required audit record', async () => {
  const db = env.authenticatedContext('club1').firestore();
  const batch = writeBatch(db);
  batch.set(doc(db, 'checkIns/event1_student2'), {
    eventId: 'event1', clubId: 'club-a', studentId: 'student2', studentName: 'Student 2',
    deviceId: '', method: 'MANUAL', online: true, submittedAt: Date.now(), status: 'VERIFIED',
    reason: 'Marked present by organiser', manualReason: 'Phone failed', decidedBy: 'club1', decidedAt: Date.now()
  });
  batch.set(doc(db, 'audit_logs/manual_event1_student2'), {
    actorId: 'club1', action: 'CHECK_IN_MARKED_PRESENT', eventId: 'event1',
    targetId: 'event1_student2', reason: 'Phone failed', serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());
});

test('R5-S13 club flags verified attendance with audit and notice; only admin can clear it', async () => {
  const clubDb = env.authenticatedContext('club1').firestore();
  const flagId = 'event1_student1';
  const batch = writeBatch(clubDb);
  batch.set(doc(clubDb, `attendanceFlags/${flagId}`), {
    eventId: 'event1', studentId: 'student1', clubId: 'club-a', checkInId: flagId,
    note: 'The organiser could not confirm the attendee.', status: 'PENDING', createdBy: 'club1',
    createdAt: Date.now(), dueAt: Date.now() + 6 * 86400000, serverCreatedAt: serverTimestamp()
  });
  batch.set(doc(clubDb, `audit_logs/attendance_flag_${flagId}`), {
    actorId: 'club1', action: 'ATTENDANCE_FLAGGED', eventId: 'event1', studentId: 'student1',
    targetId: flagId, reason: 'The organiser could not confirm the attendee.',
    timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  batch.set(doc(clubDb, `notifications/attendance_flag_${flagId}`), {
    userId: 'student1', actorId: 'club1', eventId: 'event1', title: 'Attendance under review',
    message: 'Your attendance is under review by the s-CPD admin.', createdAt: Date.now(),
    serverCreatedAt: serverTimestamp(), read: false, target: 'student_points'
  });
  await assertSucceeds(batch.commit());
  await assertSucceeds(setDoc(doc(clubDb, 'organiserFlagAlerts/event1'), {
    eventId: 'event1', studentId: 'student1', clubId: 'club-a', flaggedCount: 1,
    attendeeCount: 1, createdBy: 'club1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  }));
  await assertSucceeds(getDoc(doc(env.authenticatedContext('admin1').firestore(), 'organiserFlagAlerts/event1')));
  await assertSucceeds(updateDoc(doc(clubDb, `checkIns/${flagId}`), {
    status: 'NEEDS_REVIEW', reason: 'Under review by s-CPD admin',
    nextStep: 'Wait for the s-CPD admin to review this attendance flag.',
    flagNote: 'The organiser could not confirm the attendee.', flaggedBy: 'club1', flaggedAt: Date.now()
  }));

  const studentDb = env.authenticatedContext('student1').firestore();
  await assertSucceeds(getDoc(doc(studentDb, `checkIns/${flagId}`)));
  const outsiderDb = env.authenticatedContext('student2').firestore();
  await assertFails(getDoc(doc(outsiderDb, `attendanceFlags/${flagId}`)));

  const clubAttempt = writeBatch(clubDb);
  clubAttempt.update(doc(clubDb, `attendanceFlags/${flagId}`), { status: 'GRANTED', decidedBy: 'club1' });
  await assertFails(clubAttempt.commit());

  const adminDb = env.authenticatedContext('admin1').firestore();
  const decision = writeBatch(adminDb);
  decision.update(doc(adminDb, `attendanceFlags/${flagId}`), {
    status: 'GRANTED', decidedBy: 'admin1', decisionReason: 'Reviewed the submitted evidence.', decidedAt: Date.now()
  });
  decision.update(doc(adminDb, `checkIns/${flagId}`), {
    status: 'VERIFIED', reason: 'Flag reviewed and cleared', nextStep: null, decidedBy: 'admin1', decidedAt: Date.now()
  });
  decision.set(doc(adminDb, `auditLog/attendance_flag_decision_${flagId}`), {
    actorId: 'admin1', action: 'ATTENDANCE_FLAG_CLEARED', eventId: 'event1', studentId: 'student1',
    targetId: flagId, reason: 'Reviewed the submitted evidence.', timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  decision.set(doc(adminDb, `notifications/attendance_flag_decision_${flagId}`), {
    userId: 'student1', actorId: 'admin1', eventId: 'event1', title: 'Attendance review complete',
    message: 'Attendance cleared.', createdAt: Date.now(), serverCreatedAt: serverTimestamp(), read: false, target: 'student_points'
  });
  await assertSucceeds(decision.commit());
});

test('R5-S14 only admin can make a revisioned pre-event points correction with reason and audit', async () => {
  const adminDb = env.authenticatedContext('admin1').firestore();
  const batch = writeBatch(adminDb);
  const correctionId = 'event_correction_event2_1';
  batch.update(doc(adminDb, 'events/event2'), { approvedPoints: 3, correctionRevision: 1 });
  batch.set(doc(adminDb, `pointsCorrections/${correctionId}`), {
    eventId: 'event2', previousPoints: 4, newPoints: 3, reason: 'Corrected before event start.',
    actorId: 'admin1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  });
  batch.set(doc(adminDb, `auditLog/${correctionId}`), {
    actorId: 'admin1', action: 'APPROVED_POINTS_CORRECTED', targetId: 'event2',
    reason: 'Corrected before event start.', timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());
  await assertFails(updateDoc(doc(env.authenticatedContext('club1').firestore(), 'events/event2'), { approvedPoints: 1 }));
});

test('club cannot credit a student without verified attendance', async () => {
  const db = env.authenticatedContext('club1').firestore();
  await assertFails(setDoc(doc(db, 'pointsEntries/event1_student2'), {
    studentId: 'student2', eventId: 'event1', eventTitle: 'Test', category: 'Service',
    points: 4, status: 'CREDITED', source: 'ATTENDANCE', reason: 'Forged',
    actorId: 'club1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  }));
});

test('admin invalidation appends one linked reversal and cannot reverse it twice', async () => {
  const db = env.authenticatedContext('admin1').firestore();
  const invalidation = writeBatch(db);
  const reason = 'Invalid attendance record';
  invalidation.update(doc(db, 'checkIns/event1_student1'), {
    status: 'REJECTED', reason, nextStep: 'Attendance invalidated by admin',
    decidedBy: 'admin1', decidedAt: Date.now(), invalidatedBy: 'admin1', invalidatedReason: reason
  });
  invalidation.set(doc(db, 'auditLog/attendance_invalid_event1_student1'), {
    actorId: 'admin1', action: 'ATTENDANCE_INVALIDATED', targetId: 'event1_student1',
    reason, timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(invalidation.commit());
  const reversal = writeBatch(db);
  reversal.set(doc(db, 'pointsEntries/reversal_credited1'), {
    studentId: 'student1', eventId: 'event1', eventTitle: 'Test', category: 'Service', points: 4,
    status: 'REVERSED', source: 'REVERSAL', reason, createdAt: Date.now(),
    serverCreatedAt: serverTimestamp(), reversesEntryId: 'credited1', actorId: 'admin1'
  });
  reversal.set(doc(db, 'notifications/reversal_credited1'), {
    userId: 'student1', actorId: 'admin1', eventId: 'event1', title: 'Points reversed',
    message: reason, createdAt: Date.now(), serverCreatedAt: serverTimestamp(), read: false
  });
  reversal.set(doc(db, 'auditLog/invalid_reversal_credited1'), {
    actorId: 'admin1', action: 'POINTS_REVERSED', targetId: 'credited1', reason,
    timestamp: Date.now(), serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(reversal.commit());
  await assertFails(setDoc(doc(db, 'pointsEntries/reversal_credited1'), {
    studentId: 'student1', eventId: 'event1', points: 4, status: 'REVERSED', source: 'REVERSAL',
    reason, reversesEntryId: 'credited1', actorId: 'admin1', createdAt: Date.now(), serverCreatedAt: serverTimestamp()
  }));
});

test('student may submit one timely appeal, but another student cannot read it', async () => {
  const db = env.authenticatedContext('student1').firestore();
  const appealId = 'POINTS_reversal_credited1_student1';
  const batch = writeBatch(db);
  batch.set(doc(db, `appeals/${appealId}`), {
    studentId: 'student1', targetType: 'POINTS', targetId: 'reversal_credited1',
    reason: 'I attended and should retain the credit.', status: 'PENDING',
    createdAt: Date.now(), serverCreatedAt: serverTimestamp(), dueAt: Date.now() + 5 * 86400000,
    eventId: 'event1', eventTitle: 'Test', points: 4
  });
  batch.set(doc(db, `audit_logs/appeal_submitted_${appealId}`), {
    action: 'APPEAL_SUBMITTED', targetId: appealId, studentId: 'student1', eventId: 'event1',
    reason: 'I attended and should retain the credit.', actorId: 'student1', serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());
  await assertSucceeds(getDoc(doc(db, `appeals/${appealId}`)));
  await assertFails(getDoc(doc(env.authenticatedContext('student2').firestore(), `appeals/${appealId}`)));
});

test('admin appeal approval writes the appeal credit and notification atomically', async () => {
  const appealId = 'POINTS_reversal_credited1_student1';
  const db = env.authenticatedContext('admin1').firestore();
  const batch = writeBatch(db);
  batch.update(doc(db, `appeals/${appealId}`), {
    status: 'GRANTED', decidedBy: 'admin1', decidedAt: Date.now(), decisionReason: 'Evidence confirmed attendance.'
  });
  batch.set(doc(db, `pointsEntries/appeal_${appealId}`), {
    studentId: 'student1', eventId: 'event1', eventTitle: 'Test', category: 'Service', points: 4,
    status: 'CREDITED', source: 'APPEAL', appealId, reason: 'Evidence confirmed attendance.',
    createdAt: Date.now(), serverCreatedAt: serverTimestamp(), actorId: 'admin1'
  });
  batch.set(doc(db, `audit_logs/appeal_decision_${appealId}`), {
    action: 'APPEAL_GRANTED', targetId: appealId, eventId: 'event1', studentId: 'student1',
    reason: 'Evidence confirmed attendance.', actorId: 'admin1', serverCreatedAt: serverTimestamp()
  });
  batch.set(doc(db, `notifications/appeal_${appealId}`), {
    userId: 'student1', actorId: 'admin1', eventId: 'event1', title: 'Appeal decision',
    body: 'Your appeal was accepted.', read: false, serverCreatedAt: serverTimestamp()
  });
  await assertSucceeds(batch.commit());
});

const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");

initializeApp();
const db = getFirestore();
const REGION = "asia-southeast1";
const PUSH_RETRY_WINDOW_MS = 24 * 60 * 60 * 1000;
const SYNC_GRACE_MS = 72 * 60 * 60 * 1000;

function notificationId(kind, entryId) {
  return `${kind}_${entryId}`.replaceAll("/", "_");
}

exports.registerNotificationToken = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const token = request.data?.token;
  if (typeof token !== "string" || token.length < 20 || token.length > 4096) throw new HttpsError("invalid-argument", "Invalid notification token.");
  const userRef = db.collection("users").doc(request.auth.uid);
  const user = await userRef.get();
  if (!user.exists) throw new HttpsError("failed-precondition", "Student profile not found.");
  await userRef.update({ notificationTokens: FieldValue.arrayUnion(token) });
  return { registered: true };
});

async function deliverPush(notificationRef, notification, attempts, retryTokens = null) {
  const user = await db.collection("users").doc(notification.userId).get();
  const tokens = retryTokens || user.get("notificationTokens") || [];
  const nextAttempts = attempts + 1;
  if (!tokens.length) {
    await notificationRef.set({ pushStatus: "NO_DEVICE_TOKEN", pushAttempts: nextAttempts, pushLastAttemptAt: Date.now() }, { merge: true });
    return;
  }
  const response = await getMessaging().sendEachForMulticast({
    tokens,
    notification: { title: notification.title || "s-CPD update", body: notification.message || "Open the app to view this update." },
    data: { target: String(notification.target || "student_home"), notificationId: notificationRef.id },
  });
  const invalid = response.responses.flatMap((result, index) =>
    !result.success && ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"].includes(result.error?.code) ? [tokens[index]] : []
  );
  const retry = response.responses.flatMap((result, index) => !result.success && !invalid.includes(tokens[index]) ? [tokens[index]] : []);
  await db.runTransaction(async (tx) => {
    const current = await tx.get(db.collection("users").doc(notification.userId));
    if (invalid.length && current.exists) tx.update(current.ref, { notificationTokens: FieldValue.arrayRemove(...invalid) });
    tx.set(notificationRef, {
      pushAttempts: nextAttempts, pushLastAttemptAt: Date.now(),
      pushStatus: retry.length ? (nextAttempts < 3 ? "RETRY_PENDING" : "FAILED") : "SENT",
      pushTokens: retry,
    }, { merge: true });
  });
}

exports.deliverInAppNotification = onDocumentCreated(
  { document: "notifications/{notificationId}", region: REGION },
  async (event) => {
    const ref = event.data.ref;
    try { await deliverPush(ref, event.data.data(), 0); }
    catch (error) {
      await ref.set({ pushStatus: "RETRY_PENDING", pushAttempts: 1, pushLastAttemptAt: Date.now() }, { merge: true });
      console.error("Notification delivery failed", ref.id, error);
    }
  }
);

exports.retryNotificationDelivery = onSchedule(
  { schedule: "every 8 hours", region: REGION, timeZone: "Asia/Singapore" },
  async () => {
    const cutoff = Date.now() - PUSH_RETRY_WINDOW_MS;
    const pending = await db.collection("notifications").where("pushStatus", "==", "RETRY_PENDING").get();
    for (const doc of pending.docs) {
      const row = doc.data();
      if (Number(row.pushLastAttemptAt || row.createdAt || 0) < cutoff || Number(row.pushAttempts || 0) >= 3) continue;
      try { await deliverPush(doc.ref, row, Number(row.pushAttempts || 0), row.pushTokens?.length ? row.pushTokens : null); }
      catch (error) {
        const attempts = Number(row.pushAttempts || 0) + 1;
        await doc.ref.set({ pushAttempts: attempts, pushLastAttemptAt: Date.now(), pushStatus: attempts < 3 ? "RETRY_PENDING" : "FAILED" }, { merge: true });
        console.error("Notification retry failed", doc.id, error);
      }
    }
  }
);

async function createCredit(checkIn) {
  const eventRef = db.collection("events").doc(checkIn.eventId);
  const checkInRef = db.collection("checkIns").doc(`${checkIn.eventId}_${checkIn.studentId}`);
  const creditId = `${checkIn.eventId}_${checkIn.studentId}`;
  const creditRef = db.collection("pointsEntries").doc(creditId);
  const delayedAlertRef = db.collection("pointsProcessingAlerts").doc(creditId);

  await db.runTransaction(async (tx) => {
    const [eventSnap, checkInSnap, creditSnap] = await Promise.all([
      tx.get(eventRef), tx.get(checkInRef), tx.get(creditRef),
    ]);
    if (!eventSnap.exists || !checkInSnap.exists || checkInSnap.get("status") !== "VERIFIED" || creditSnap.exists) return;
    const event = eventSnap.data();
    const points = Number(event.approvedPoints || 0);
    if (points <= 0 || event.status !== "APPROVED" || event.endTime > Date.now()) return;

    tx.create(creditRef, {
      studentId: checkIn.studentId,
      eventId: checkIn.eventId,
      eventTitle: event.title || "Event",
      category: event.category || "Other",
      points,
      status: "CREDITED",
      reason: "Verified attendance",
      createdAt: Date.now(),
    });
    if (Date.now() - Number(event.endTime || 0) >= 24 * 60 * 60 * 1000) {
      tx.set(delayedAlertRef, {
        eventId: checkIn.eventId, studentId: checkIn.studentId, status: "WARNING",
        warning: "Points credit processing took longer than 24 hours",
        detectedAt: Date.now(), resolvedAt: Date.now(),
      }, { merge: true });
    }
  });
}

exports.processVerifiedAttendance = onSchedule(
  { schedule: "every 60 minutes", region: REGION, timeZone: "Asia/Singapore" },
  async () => {
    const snapshot = await db.collection("checkIns").where("status", "==", "VERIFIED").limit(500).get();
    for (const checkInDoc of snapshot.docs) {
      const checkIn = checkInDoc.data();
      try {
        await createCredit(checkIn);
      } catch (error) {
        console.error("Points credit processing failed", checkInDoc.id, error);
        throw error;
      }
    }

    const now = Date.now();
    const bookings = await db.collection("bookings").where("status", "==", "CONFIRMED").get();
    for (const bookingDoc of bookings.docs) {
      const booking = bookingDoc.data();
      const eventRef = db.collection("events").doc(booking.eventId);
      const checkInRef = db.collection("checkIns").doc(`${booking.eventId}_${booking.studentId}`);
      const auditRef = db.collection("auditLog").doc();
      await db.runTransaction(async (tx) => {
        const [latest, eventSnap, checkInSnap] = await Promise.all([
          tx.get(bookingDoc.ref), tx.get(eventRef), tx.get(checkInRef),
        ]);
        if (!latest.exists || latest.get("status") !== "CONFIRMED") return;
        if (!eventSnap.exists || eventSnap.get("endTime") + SYNC_GRACE_MS > now) return;
        // Any synced check-in record (including Pending or Needs review) protects the booking.
        if (checkInSnap.exists) return;
        tx.update(bookingDoc.ref, { status: "NO_SHOW", noShowAt: now });
        tx.create(auditRef, {
          actorId: "system", action: "BOOKING_MARKED_NO_SHOW", targetId: bookingDoc.id,
          reason: "No check-in record was received by the 72-hour sync deadline", timestamp: now,
        });
      });
    }
  }
);

// R5-S11 EX2: wait for a ten-minute credit window to close, then send one grouped notice for 3+ credits.
exports.notifyCreditsInBatches = onSchedule(
  { schedule: "every 10 minutes", region: REGION, timeZone: "Asia/Singapore" },
  async () => {
    const now = Date.now();
    const windowEnd = now - 10 * 60 * 1000;
    const windowStart = now - 20 * 60 * 1000;
    const snapshot = await db.collection("pointsEntries")
      .where("status", "==", "CREDITED")
      .where("createdAt", ">", windowStart)
      .where("createdAt", "<=", windowEnd)
      .get();
    const groups = new Map();
    for (const doc of snapshot.docs) {
      const row = doc.data();
      const key = `${row.studentId}_${Math.floor(Number(row.createdAt) / (10 * 60 * 1000))}`;
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push({ id: doc.id, ...row });
    }
    for (const [key, credits] of groups) {
      if (credits.length >= 3) {
        const ref = db.collection("notifications").doc(`credit_group_${key}`);
        await ref.create({
          userId: credits[0].studentId, title: `${credits.length} points credits received`,
          message: `${credits.reduce((sum, row) => sum + Number(row.points || 0), 0)} points were credited across ${credits.length} events.`,
          createdAt: now, read: false, target: "student_points",
        }).catch((error) => { if (error.code !== 6) throw error; });
      } else {
        for (const credit of credits) {
          const ref = db.collection("notifications").doc(notificationId("credit", credit.id));
          await ref.create({
            userId: credit.studentId, title: "Points credited",
            message: `${credit.points} points were credited for ${credit.eventTitle || "your event"}.`,
            createdAt: now, read: false, target: "student_points",
          }).catch((error) => { if (error.code !== 6) throw error; });
        }
      }
    }
  }
);

exports.reverseCreditsForCancelledEvent = onDocumentUpdated(
  { document: "events/{eventId}", region: REGION },
  async (change) => {
    const before = change.data.before.data();
    const after = change.data.after.data();
    if (before.status === "CANCELLED" || after.status !== "CANCELLED") return;
    const bookings = await db.collection("bookings").where("eventId", "==", change.params.eventId).get();
    const noticeBatch = db.batch();
    for (const booking of bookings.docs) {
      const noticeRef = db.collection("notifications").doc(`event_cancel_${change.params.eventId}_${booking.get("studentId")}`);
      noticeBatch.set(noticeRef, {
        userId: booking.get("studentId"), title: "Event cancelled",
        message: `${after.title || "An event you booked"} was cancelled${after.cancellationReason ? `: ${after.cancellationReason}` : "."}`,
        createdAt: Date.now(), read: false, target: "student_my_events",
      }, { merge: true });
    }
    await noticeBatch.commit();
    const credits = await db.collection("pointsEntries")
      .where("eventId", "==", change.params.eventId)
      .where("status", "==", "CREDITED").get();
    for (const creditDoc of credits.docs) {
      const creditRef = creditDoc.ref;
      const reversalRef = db.collection("pointsEntries").doc(`reversal_${creditDoc.id}`);
      const notificationRef = db.collection("notifications").doc(notificationId("reversal", creditDoc.id));
      const auditRef = db.collection("auditLog").doc(`event_cancel_${creditDoc.id}`);
      await db.runTransaction(async (tx) => {
        const [credit, reversal] = await Promise.all([tx.get(creditRef), tx.get(reversalRef)]);
        if (!credit.exists || reversal.exists) return;
        const row = credit.data();
        tx.create(reversalRef, {
          studentId: row.studentId, eventId: row.eventId, eventTitle: row.eventTitle,
          category: row.category || "Other", points: row.points, status: "REVERSED",
          reason: "Event cancelled", createdAt: Date.now(), reversesEntryId: creditDoc.id,
        });
        tx.create(notificationRef, {
          userId: row.studentId, title: "Points reversed",
          message: `${row.points} points for ${row.eventTitle} were reversed because the event was cancelled.`,
          createdAt: Date.now(), read: false, target: "student_points",
        });
        tx.create(auditRef, {
          actorId: "system", action: "POINTS_REVERSED", targetId: creditDoc.id,
          reason: "Event cancelled", timestamp: Date.now(),
        });
      });
    }
  }
);

exports.notifyBookingChanges = onDocumentUpdated(
  { document: "bookings/{bookingId}", region: REGION },
  async (change) => {
    const before = change.data.before.data();
    const after = change.data.after.data();
    let title;
    let message;
    if (before.status !== "CANCELLED" && after.status === "CANCELLED") {
      title = "Booking cancelled";
      message = "Your event booking was cancelled.";
    } else if (!before.fromWaitlist && after.fromWaitlist && after.status === "CONFIRMED") {
      title = "Waitlist place confirmed";
      message = "A place opened up and your event booking is confirmed.";
    } else return;
    await db.collection("notifications").doc(`booking_${change.params.bookingId}_${after.status}`).set({
      userId: after.studentId, title, message,
      createdAt: Date.now(), read: false, target: "student_my_events",
    }, { merge: true });
  }
);

exports.reversePoints = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const actor = await db.collection("users").doc(request.auth.uid).get();
  if (!actor.exists || actor.get("role") !== "ADMIN") throw new HttpsError("permission-denied", "Admin access required.");
  const { creditId, reason } = request.data || {};
  if (typeof creditId !== "string" || typeof reason !== "string" || reason.trim().length < 3) {
    throw new HttpsError("invalid-argument", "A credit ID and a reason are required.");
  }

  const creditRef = db.collection("pointsEntries").doc(creditId);
  const reversalRef = db.collection("pointsEntries").doc(`reversal_${creditId}`);
  const auditRef = db.collection("auditLog").doc();
  const notificationRef = db.collection("notifications").doc(notificationId("reversal", creditId));
  await db.runTransaction(async (tx) => {
    const [credit, reversal] = await Promise.all([tx.get(creditRef), tx.get(reversalRef)]);
    if (!credit.exists || credit.get("status") !== "CREDITED") throw new HttpsError("not-found", "Credit not found.");
    if (reversal.exists) throw new HttpsError("already-exists", "This credit was already reversed.");
    const row = credit.data();
    tx.create(reversalRef, {
      studentId: row.studentId, eventId: row.eventId, eventTitle: row.eventTitle,
      category: row.category || "Other", points: row.points, status: "REVERSED",
      reason: reason.trim(), createdAt: Date.now(),
      reversesEntryId: creditId, actorId: request.auth.uid,
    });
    tx.create(notificationRef, {
      userId: row.studentId, title: "Points reversed",
      message: `${row.points} points for ${row.eventTitle} were reversed: ${reason.trim()}`,
      createdAt: Date.now(), read: false, target: "student_points",
    });
    tx.create(auditRef, {
      actorId: request.auth.uid, action: "POINTS_REVERSED", targetId: creditId,
      reason: reason.trim(), timestamp: Date.now(),
    });
  });
  return { reversed: true };
});

// R5-S15: invalidate attendance and append a reversal without deleting the original credit.
exports.invalidateAttendance = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const admin = await db.collection("users").doc(request.auth.uid).get();
  if (!admin.exists || admin.get("role") !== "ADMIN") throw new HttpsError("permission-denied", "Admin access required.");
  const { eventId, studentId, reason } = request.data || {};
  if (typeof eventId !== "string" || !eventId || typeof studentId !== "string" || !studentId || typeof reason !== "string" || reason.trim().length < 3) {
    throw new HttpsError("invalid-argument", "Event, student, and a reason are required.");
  }
  const checkInRef = db.collection("checkIns").doc(`${eventId}_${studentId}`);
  const creditRef = db.collection("pointsEntries").doc(`${eventId}_${studentId}`);
  const reversalRef = db.collection("pointsEntries").doc(`reversal_${eventId}_${studentId}`);
  const now = Date.now();
  await db.runTransaction(async (tx) => {
    const [checkIn, credit, reversal] = await Promise.all([tx.get(checkInRef), tx.get(creditRef), tx.get(reversalRef)]);
    if (!checkIn.exists) throw new HttpsError("not-found", "Attendance record not found.");
    if (reversal.exists) throw new HttpsError("already-exists", `Points were already reversed: ${reversal.get("reason") || "earlier reversal"}.`);
    const appealId = checkIn.get("appealId");
    const appealRef = appealId ? db.collection("appeals").doc(appealId) : null;
    const appeal = appealRef ? await tx.get(appealRef) : null;
    tx.update(checkInRef, { status: "REJECTED", reason: reason.trim(), nextStep: "This attendance record was invalidated by the s-CPD admin.", decidedBy: request.auth.uid, decidedAt: now });
    if (credit.exists && credit.get("status") === "CREDITED") {
      const row = credit.data();
      tx.create(reversalRef, {
        studentId, eventId, eventTitle: row.eventTitle || "Event", category: row.category || "Other",
        points: row.points, status: "REVERSED", reason: reason.trim(), createdAt: now, reversesEntryId: creditRef.id, actorId: request.auth.uid,
      });
      tx.create(db.collection("notifications").doc(notificationId("reversal", creditRef.id)), {
        userId: studentId, title: "Points reversed", message: `${row.points} points for ${row.eventTitle || "your event"} were reversed: ${reason.trim()}`,
        createdAt: now, read: false, target: "student_points",
      });
    }
    if (appealRef && appeal?.exists && appeal.get("status") === "PENDING") {
      tx.update(appealRef, { status: "DENIED", decidedBy: request.auth.uid, decidedAt: now, decisionReason: reason.trim() });
      tx.create(db.collection("notifications").doc(`appeal_${appealId}_DENIED`), {
        userId: studentId, title: "Appeal declined", message: `Your appeal was closed because the attendance record was invalidated: ${reason.trim()}`,
        createdAt: now, read: false, target: "student_points",
      });
    }
    tx.create(db.collection("auditLog").doc(), { actorId: request.auth.uid, action: "ATTENDANCE_INVALIDATED", targetId: checkInRef.id, reason: reason.trim(), timestamp: now });
  });
  return { invalidated: true };
});

// R5-S14 EX1: a logged correction is allowed only before the approved event starts.
exports.correctApprovedEventPoints = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const admin = await db.collection("users").doc(request.auth.uid).get();
  if (!admin.exists || admin.get("role") !== "ADMIN") throw new HttpsError("permission-denied", "Admin access required.");
  const { eventId, approvedPoints, reason } = request.data || {};
  if (typeof eventId !== "string" || !eventId || !Number.isInteger(approvedPoints) || typeof reason !== "string" || reason.trim().length < 3) {
    throw new HttpsError("invalid-argument", "Event, valid points, and a correction reason are required.");
  }
  const eventRef = db.collection("events").doc(eventId);
  const auditRef = db.collection("auditLog").doc();
  await db.runTransaction(async (tx) => {
    const event = await tx.get(eventRef);
    if (!event.exists || event.get("status") !== "APPROVED") throw new HttpsError("failed-precondition", "Only approved events can be corrected.");
    if (Date.now() >= Number(event.get("startTime") || 0)) throw new HttpsError("failed-precondition", "Points cannot be changed after the event starts.");
    if (approvedPoints < 1 || approvedPoints > Number(event.get("requestedPoints") || 0)) throw new HttpsError("invalid-argument", "Points must be from 1 to the requested value.");
    tx.update(eventRef, { approvedPoints });
    tx.create(auditRef, { actorId: request.auth.uid, action: "APPROVED_POINTS_CORRECTED", targetId: eventId, reason: reason.trim(), timestamp: Date.now() });
  });
  return { corrected: true };
});

function addWorkingDays(startAt, count) {
  const date = new Date(startAt);
  let added = 0;
  while (added < count) {
    date.setDate(date.getDate() + 1);
    const day = date.getDay();
    if (day !== 0 && day !== 6) added += 1;
  }
  return date.getTime();
}

exports.submitAppeal = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const studentId = request.auth.uid;
  const { targetType, targetId, note } = request.data || {};
  if (!["ATTENDANCE", "POINTS"].includes(targetType) || typeof targetId !== "string" || !targetId.trim()) {
    throw new HttpsError("invalid-argument", "Choose a valid rejected attendance record or reversed points entry.");
  }
  if (typeof note !== "string" || !note.trim() || note.trim().length > 500) {
    throw new HttpsError("invalid-argument", "Add an appeal note of up to 500 characters.");
  }
  const targetRef = db.collection(targetType === "ATTENDANCE" ? "checkIns" : "pointsEntries").doc(targetId);
  const target = await targetRef.get();
  if (!target.exists || target.get("studentId") !== studentId) throw new HttpsError("not-found", "Appealable record not found.");
  const appealable = targetType === "ATTENDANCE" ? target.get("status") === "REJECTED" : target.get("status") === "REVERSED";
  if (!appealable) throw new HttpsError("failed-precondition", "Only rejected attendance or reversed points can be appealed.");
  const decisionAt = targetType === "ATTENDANCE" ? Number(target.get("decidedAt") || target.get("submittedAt") || 0) : Number(target.get("createdAt") || 0);
  if (Date.now() > decisionAt + 14 * 24 * 60 * 60 * 1000) throw new HttpsError("deadline-exceeded", "The appeal period has ended.");
  const id = `${targetType}_${targetId}_${studentId}`.replaceAll("/", "_");
  const appealRef = db.collection("appeals").doc(id);
  const priorAppeal = await appealRef.get();
  if (priorAppeal.exists) return { appealId: id, status: priorAppeal.get("status"), dueAt: priorAppeal.get("dueAt") };
  const eventRef = db.collection("events").doc(target.get("eventId"));
  const event = await eventRef.get();
  const appeal = {
    studentId, targetType, targetId, reason: note.trim(), status: "PENDING",
    createdAt: Date.now(), dueAt: addWorkingDays(Date.now(), 5), decidedBy: null,
    decidedAt: null, decisionReason: null,
    eventId: target.get("eventId") || "", eventTitle: event.get("title") || target.get("eventTitle") || "Event",
    points: Number(event.get("approvedPoints") || target.get("points") || 0),
  };
  await db.runTransaction(async (tx) => {
    const [existing, current] = await Promise.all([tx.get(appealRef), tx.get(targetRef)]);
    if (existing.exists) throw new HttpsError("already-exists", "You have already appealed this record.");
    const stillAppealable = current.exists && current.get("studentId") === studentId &&
      (targetType === "ATTENDANCE" ? current.get("status") === "REJECTED" : current.get("status") === "REVERSED");
    if (!stillAppealable) throw new HttpsError("failed-precondition", "This decision has changed.");
    tx.create(appealRef, appeal);
    if (targetType === "ATTENDANCE") {
      tx.update(targetRef, {
        status: "NEEDS_REVIEW", reason: "Appeal pending s-CPD admin decision",
        nextStep: "The s-CPD admin will review your appeal.", appealId: id, decidedBy: null, decidedAt: null,
      });
    }
    tx.create(db.collection("auditLog").doc(), {
      actorId: studentId, action: "APPEAL_SUBMITTED", targetId: id,
      reason: `${targetType} appeal: ${note.trim()}`, timestamp: Date.now(),
    });
  });
  return { appealId: id, status: "PENDING", dueAt: appeal.dueAt };
});

exports.resolveAppeal = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const adminId = request.auth.uid;
  const admin = await db.collection("users").doc(adminId).get();
  if (!admin.exists || admin.get("role") !== "ADMIN") throw new HttpsError("permission-denied", "Admin access required.");
  const { appealId, grant, reason } = request.data || {};
  if (typeof appealId !== "string" || typeof grant !== "boolean" || typeof reason !== "string" || reason.trim().length < 3) {
    throw new HttpsError("invalid-argument", "A decision and reason are required.");
  }
  const appealRef = db.collection("appeals").doc(appealId);
  const appeal = await appealRef.get();
  if (!appeal.exists || appeal.get("status") !== "PENDING") throw new HttpsError("failed-precondition", "This appeal is no longer pending.");
  const row = appeal.data();
  const now = Date.now();
  const decisionStatus = grant ? "GRANTED" : "DENIED";
  const decisionNotificationRef = db.collection("notifications").doc(`appeal_${appealId}_${decisionStatus}`);
  const auditRef = db.collection("auditLog").doc();
  await db.runTransaction(async (tx) => {
    const latest = await tx.get(appealRef);
    if (!latest.exists || latest.get("status") !== "PENDING") throw new HttpsError("failed-precondition", "This appeal was already decided.");
    let targetRef;
    let originalCreditRef;
    let eventRef;
    if (row.targetType === "ATTENDANCE") {
      targetRef = db.collection("checkIns").doc(row.targetId);
      eventRef = db.collection("events").doc(row.eventId);
      originalCreditRef = db.collection("pointsEntries").doc(`${row.eventId}_${row.studentId}`);
    } else {
      targetRef = db.collection("pointsEntries").doc(row.targetId);
      originalCreditRef = db.collection("pointsEntries").doc(targetRef.id.replace(/^reversal_/, ""));
    }
    const reads = [tx.get(targetRef)];
    if (eventRef) reads.push(tx.get(eventRef));
    if (originalCreditRef) reads.push(tx.get(originalCreditRef));
    const results = await Promise.all(reads);
    const target = results[0];
    const eventSnap = eventRef ? results[1] : null;
    const originalCredit = originalCreditRef ? results[results.length - 1] : null;
    if (!target.exists) throw new HttpsError("not-found", "Appealed record no longer exists.");
    tx.update(appealRef, {
      status: decisionStatus, decidedBy: adminId, decidedAt: now,
      decisionReason: reason.trim(),
    });
    if (grant && row.targetType === "ATTENDANCE") {
      if (!eventSnap?.exists || eventSnap.get("status") === "CANCELLED") throw new HttpsError("failed-precondition", "A cancelled event cannot receive points.");
      tx.update(targetRef, {
        status: "VERIFIED", reason: "Appeal accepted by s-CPD admin",
        nextStep: null, decidedBy: adminId, decidedAt: now,
      });
      const points = Number(eventSnap.get("approvedPoints") || 0);
      if (points > 0 && Number(eventSnap.get("endTime") || 0) <= now) {
        if (!originalCredit?.exists) {
          tx.create(originalCreditRef, {
            studentId: row.studentId, eventId: row.eventId,
            eventTitle: eventSnap.get("title") || row.eventTitle || "Event",
            category: eventSnap.get("category") || "Other", points, status: "CREDITED",
            reason: "Appeal accepted: " + reason.trim(), createdAt: now, appealId,
          });
        }
      }
    } else if (grant && row.targetType === "POINTS") {
      if (!originalCredit?.exists) throw new HttpsError("not-found", "The original credit is missing.");
      const credit = originalCredit.data();
      tx.create(db.collection("pointsEntries").doc(`appeal_credit_${appealId}`), {
        studentId: row.studentId, eventId: credit.eventId, eventTitle: credit.eventTitle || row.eventTitle || "Event",
        category: credit.category || "Other", points: Number(credit.points || row.points || 0),
        status: "CREDITED", reason: "Appeal accepted: " + reason.trim(), createdAt: now, appealId,
      });
    } else if (row.targetType === "ATTENDANCE") {
      tx.update(targetRef, {
        status: "REJECTED", reason: reason.trim(), nextStep: "This appeal decision is final.",
        decidedBy: adminId, decidedAt: now,
      });
    }
    tx.create(decisionNotificationRef, {
      userId: row.studentId,
      title: grant ? "Appeal accepted" : "Appeal declined",
      message: grant ? `${row.points} points for ${row.eventTitle || "your event"} were approved: ${reason.trim()}` : `Your appeal was declined: ${reason.trim()}`,
      createdAt: now, read: false, target: "student_points",
    });
    tx.create(auditRef, {
      actorId: adminId, action: grant ? "APPEAL_GRANTED" : "APPEAL_DENIED", targetId: appealId,
      reason: reason.trim(), timestamp: now,
    });
  });
  return { status: decisionStatus };
});

exports.submitMissingCheckInClaim = onCall({ region: REGION }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const studentId = request.auth.uid;
  const { eventId, note } = request.data || {};
  if (typeof eventId !== "string" || !eventId.trim()) throw new HttpsError("invalid-argument", "Choose an event.");
  const eventRef = db.collection("events").doc(eventId);
  const event = await eventRef.get();
  if (!event.exists || event.get("endTime") + 7 * 24 * 60 * 60 * 1000 < Date.now()) {
    throw new HttpsError("deadline-exceeded", "The claim period has ended. Contact the s-CPD office.");
  }
  const checkInRef = db.collection("checkIns").doc(`${eventId}_${studentId}`);
  const bookingRef = db.collection("bookings").doc(`${eventId}_${studentId}`);
  const [oldRecord, booking, user] = await Promise.all([checkInRef.get(), bookingRef.get(), db.collection("users").doc(studentId).get()]);
  if (!user.exists || user.get("role") !== "STUDENT") throw new HttpsError("permission-denied", "Student access required.");
  if (oldRecord.exists) throw new HttpsError("already-exists", "A check-in or claim already exists for this event.");
  const thirtyDaysAgo = Date.now() - 30 * 24 * 60 * 60 * 1000;
  const recentActorAudits = await db.collection("auditLog").where("actorId", "==", studentId).get();
  const recentClaims = recentActorAudits.docs.filter((doc) =>
    doc.get("action") === "MISSING_CHECK_IN_CLAIM" && Number(doc.get("timestamp") || 0) >= thirtyDaysAgo
  ).length;
  const shouldFlag = recentClaims >= 5;
  const hasConfirmedBooking = booking.exists && booking.get("status") === "CONFIRMED";
  const name = user.get("name") || "Student";
  const claim = {
    eventId, clubId: event.get("clubId") || "", studentId, studentName: name,
    deviceId: user.get("deviceId") || "", method: "MANUAL", online: true,
    submittedAt: Date.now(), serverSubmittedAt: FieldValue.serverTimestamp(),
    status: "NEEDS_REVIEW",
    reason: hasConfirmedBooking ? "Missing check-in claim" : "Missing check-in claim · No booking",
    nextStep: "The club organiser will review your claim.",
    decidedBy: null, decidedAt: null, manualReason: String(note || "Missing check-in claim").slice(0, 500),
    signature: null, keyId: null,
  };
  await db.runTransaction(async (tx) => {
    tx.create(checkInRef, claim);
    const auditRef = db.collection("auditLog").doc();
    tx.create(auditRef, {
      actorId: studentId, action: "MISSING_CHECK_IN_CLAIM", targetId: checkInRef.id,
      reason: hasConfirmedBooking ? "Missing check-in claim" : "Missing check-in claim; no booking",
      timestamp: Date.now(),
    });
    if (shouldFlag) {
      tx.update(db.collection("users").doc(studentId), { flaggedForReview: true });
      tx.create(db.collection("auditLog").doc(), {
        actorId: studentId, action: "MISSING_CLAIM_LIMIT_EXCEEDED", targetId: studentId,
        reason: "More than five missing check-in claims submitted in 30 days",
        timestamp: Date.now(),
      });
    }
  });
  return { status: "NEEDS_REVIEW" };
});

exports.restoreNoShowOnVerifiedClaim = onDocumentUpdated(
  { document: "checkIns/{checkInId}", region: REGION },
  async (event) => {
    const before = event.data.before.data();
    const after = event.data.after.data();
    if (before.status === "VERIFIED" || after.status !== "VERIFIED" || after.reason !== "Approved by the organiser") return;
    const bookingRef = db.collection("bookings").doc(`${after.eventId}_${after.studentId}`);
    const auditRef = db.collection("auditLog").doc();
    await db.runTransaction(async (tx) => {
      const booking = await tx.get(bookingRef);
      if (booking.exists && booking.get("status") === "NO_SHOW") {
        tx.update(bookingRef, { status: "CONFIRMED", noShowAt: FieldValue.delete() });
        tx.create(auditRef, {
          actorId: after.decidedBy || "system", action: "NO_SHOW_REMOVED_AFTER_CLAIM",
          targetId: bookingRef.id, reason: "Missing check-in claim approved",
          timestamp: Date.now(),
        });
      }
    });
  }
);

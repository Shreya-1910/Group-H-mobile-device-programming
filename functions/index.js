const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");

initializeApp();
const db = getFirestore();
const REGION = "asia-southeast1";
const SYNC_GRACE_MS = 72 * 60 * 60 * 1000;

function notificationId(kind, entryId) {
  return `${kind}_${entryId}`.replaceAll("/", "_");
}

async function createCredit(checkIn) {
  const eventRef = db.collection("events").doc(checkIn.eventId);
  const creditId = `${checkIn.eventId}_${checkIn.studentId}`;
  const creditRef = db.collection("pointsEntries").doc(creditId);
  const notificationRef = db.collection("notifications").doc(notificationId("credit", creditId));

  await db.runTransaction(async (tx) => {
    const [eventSnap, creditSnap] = await Promise.all([tx.get(eventRef), tx.get(creditRef)]);
    if (!eventSnap.exists || creditSnap.exists) return;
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
    tx.create(notificationRef, {
      userId: checkIn.studentId,
      title: "Points credited",
      message: `${points} points were credited for ${event.title || "your event"}.`,
      createdAt: Date.now(),
      read: false,
      target: "student_points",
    });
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
    const bookings = await db.collection("bookings").where("status", "==", "CONFIRMED").limit(500).get();
    for (const bookingDoc of bookings.docs) {
      const booking = bookingDoc.data();
      const eventRef = db.collection("events").doc(booking.eventId);
      const checkInRef = db.collection("checkIns").doc(`${booking.eventId}_${booking.studentId}`);
      const [eventSnap, checkInSnap] = await Promise.all([eventRef.get(), checkInRef.get()]);
      if (!eventSnap.exists || eventSnap.get("endTime") + SYNC_GRACE_MS > now) continue;
      // Pending and Needs review records stay protected until the club decides.
      if (checkInSnap.exists && ["PENDING", "NEEDS_REVIEW", "VERIFIED"].includes(checkInSnap.get("status"))) continue;
      await db.runTransaction(async (tx) => {
        const latest = await tx.get(bookingDoc.ref);
        if (latest.exists && latest.get("status") === "CONFIRMED") {
          tx.update(bookingDoc.ref, { status: "NO_SHOW", noShowAt: Date.now() });
        }
      });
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
  const name = user.get("name") || "Student";
  const claim = {
    eventId, clubId: event.get("clubId") || "", studentId, studentName: name,
    deviceId: user.get("deviceId") || "", method: "MANUAL", online: true,
    submittedAt: Date.now(), serverSubmittedAt: FieldValue.serverTimestamp(),
    status: "NEEDS_REVIEW",
    reason: booking.exists && booking.get("status") === "CONFIRMED" ? "Missing check-in claim" : "Missing check-in claim · No booking",
    nextStep: "The club organiser will review your claim.",
    decidedBy: null, decidedAt: null, manualReason: String(note || "Missing check-in claim").slice(0, 500),
    signature: null, keyId: null,
  };
  await db.runTransaction(async (tx) => {
    tx.create(checkInRef, claim);
    const auditRef = db.collection("auditLog").doc();
    tx.create(auditRef, {
      actorId: studentId, action: "MISSING_CHECK_IN_CLAIM", targetId: checkInRef.id,
      reason: booking.exists ? "Missing check-in claim" : "Missing check-in claim; no booking",
      timestamp: Date.now(),
    });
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

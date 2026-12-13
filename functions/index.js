
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const {
  onDocumentUpdated,
  onDocumentCreated,
} = require("firebase-functions/v2/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { initializeApp } = require("firebase-admin/app");
const {
  getFirestore,
  FieldValue,
  FieldPath,
} = require("firebase-admin/firestore");

initializeApp();

const db = getFirestore();
const REGION = "asia-southeast1";
const PUSH_RETRY_WINDOW_MS = 24 * 60 * 60 * 1000;
const SYNC_GRACE_MS = 72 * 60 * 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

function notificationId(kind, entryId) {
  return `${kind}_${entryId}`.replaceAll("/", "_");
}

function isValidPoints(value) {
  return Number.isInteger(value) && value >= 1 && value <= 10;
}

function isAlreadyExistsError(error) {
  return error.code === 6 || error.code === "already-exists";
}
// ============================================================
// R5-S9: REPORT UNAUTHORISED POINTS MODIFICATION ATTEMPTS
// ============================================================

exports.reportPointsModificationAttempt = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const userId = request.auth.uid;
    const operation = String(
      request.data?.operation || "UNKNOWN"
    ).slice(0, 30);

    const targetId = String(
      request.data?.targetId || ""
    ).slice(0, 128);

    const userRef = db.collection("users").doc(userId);
    const counterRef = db
      .collection("securityCounters")
      .doc(`points_modification_${userId}`);

    const auditRef = db.collection("auditLog").doc();

    const now = Date.now();
    const thirtyDaysAgo = now - 30 * DAY_MS;

    let attemptCount = 0;

    await db.runTransaction(async (tx) => {
      const [user, counter] = await Promise.all([
        tx.get(userRef),
        tx.get(counterRef),
      ]);

      if (!user.exists) {
        throw new HttpsError(
          "not-found",
          "User profile not found."
        );
      }

      const previousStart = Number(
        counter.get("windowStartedAt") || 0
      );

      const previousCount =
        previousStart >= thirtyDaysAgo
          ? Number(counter.get("attemptCount") || 0)
          : 0;

      attemptCount = previousCount + 1;

      tx.set(counterRef, {
        userId,
        attemptCount,
        windowStartedAt:
          previousStart >= thirtyDaysAgo
            ? previousStart
            : now,
        lastAttemptAt: now,
      });

      tx.create(auditRef, {
        actorId: userId,
        action: "POINTS_MODIFICATION_ATTEMPT",
        targetId,
        operation,
        reason: "Unauthorised points modification attempt reported.",
        timestamp: now,
        createdAt: FieldValue.serverTimestamp(),
      });

      if (attemptCount >= 3) {
        tx.set(
          userRef,
          { flaggedForReview: true },
          { merge: true }
        );

        tx.create(db.collection("auditLog").doc(), {
          actorId: userId,
          action: "POINTS_MODIFICATION_LIMIT_EXCEEDED",
          targetId: userId,
          reason:
            `${attemptCount} reported points modification attempts within 30 days.`,
          timestamp: now,
        });
      }
    });

    return {
      recorded: true,
      attemptCount,
      flagged: attemptCount >= 3,
    };
  }
);

// ============================================================
// NOTIFICATION TOKEN REGISTRATION
// ============================================================

exports.registerNotificationToken = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const token = request.data?.token;

    if (
      typeof token !== "string" ||
      token.length < 20 ||
      token.length > 4096
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid notification token."
      );
    }

    const userRef = db.collection("users").doc(request.auth.uid);
    const user = await userRef.get();

    if (!user.exists) {
      throw new HttpsError(
        "failed-precondition",
        "Student profile not found."
      );
    }

    await userRef.update({
      notificationTokens: FieldValue.arrayUnion(token),
    });

    return { registered: true };
  }
);

 // ============================================================
 // PUSH NOTIFICATION DELIVERY
 // ============================================================

const MAX_PUSH_ATTEMPTS = 4; // Initial attempt + 3 retries

async function deliverPush(
  notificationRef,
  notification,
  attempts,
  retryTokens = null
) {
  const user = await db
    .collection("users")
    .doc(notification.userId)
    .get();

  const tokens =
    process.env.FUNCTIONS_EMULATOR === 'true' ? [] : (retryTokens || user.get("notificationTokens") || []);

  const nextAttempts = attempts + 1;
  const now = Date.now();
  const firstAttemptAt = Number(
    notification.pushFirstAttemptAt || now
  );

  if (!tokens.length) {
    await notificationRef.set(
      {
        pushStatus:
          nextAttempts < MAX_PUSH_ATTEMPTS
            ? "RETRY_PENDING"
            : "FAILED",
        pushAttempts: nextAttempts,
        pushFirstAttemptAt: firstAttemptAt,
        pushLastAttemptAt: now,
      },
      { merge: true }
    );
    return;
  }

  const response = await getMessaging().sendEachForMulticast({
    tokens,
    notification: {
      title: notification.title || "s-CPD update",
      body:
        notification.message ||
        "Open the app to view this update.",
    },
    data: {
      target: String(notification.target || "student_home"),
      notificationId: notificationRef.id,
    },
  });

  const invalid = response.responses.flatMap(
    (result, index) =>
      !result.success &&
      [
        "messaging/registration-token-not-registered",
        "messaging/invalid-registration-token",
      ].includes(result.error?.code)
        ? [tokens[index]]
        : []
  );

  const retry = response.responses.flatMap(
    (result, index) =>
      !result.success && !invalid.includes(tokens[index])
        ? [tokens[index]]
        : []
  );

  await db.runTransaction(async (tx) => {
    const userRef = db
      .collection("users")
      .doc(notification.userId);

    const current = await tx.get(userRef);

    if (invalid.length && current.exists) {
      tx.update(userRef, {
        notificationTokens: FieldValue.arrayRemove(...invalid),
      });
    }

    tx.set(
      notificationRef,
      {
        pushAttempts: nextAttempts,
        pushFirstAttemptAt: firstAttemptAt,
        pushLastAttemptAt: now,
        pushStatus: retry.length
          ? nextAttempts < MAX_PUSH_ATTEMPTS
            ? "RETRY_PENDING"
            : "FAILED"
          : "SENT",
        pushTokens: retry,
      },
      { merge: true }
    );
  });
}

exports.deliverInAppNotification = onDocumentCreated(
  {
    document: "notifications/{notificationId}",
    region: REGION,
  },
  async (event) => {
    const ref = event.data.ref;
    const firstAttemptAt = Date.now();

    try {
      await deliverPush(
        ref,
        {
          ...event.data.data(),
          pushFirstAttemptAt: firstAttemptAt,
        },
        0
      );
    } catch (error) {
      await ref.set(
        {
          pushStatus: "RETRY_PENDING",
          pushAttempts: 1,
          pushFirstAttemptAt: firstAttemptAt,
          pushLastAttemptAt: Date.now(),
        },
        { merge: true }
      );

      console.error(
        "Notification delivery failed",
        ref.id,
        error
      );
    }
  }
);

exports.retryNotificationDelivery = onSchedule(
  {
    schedule: "every 6 hours",
    region: REGION,
    timeZone: "Asia/Singapore",
  },
  async () => {
    const cutoff = Date.now() - PUSH_RETRY_WINDOW_MS;

    const pending = await db
      .collection("notifications")
      .where("pushStatus", "==", "RETRY_PENDING")
      .get();

    for (const doc of pending.docs) {
      const row = doc.data();

      const firstAttemptAt = Number(
        row.pushFirstAttemptAt || row.pushLastAttemptAt || 0
      );

      const attempts = Number(row.pushAttempts || 0);

      if (
        firstAttemptAt < cutoff ||
        attempts >= MAX_PUSH_ATTEMPTS
      ) {
        continue;
      }

      try {
        await deliverPush(
          doc.ref,
          row,
          attempts,
          row.pushTokens?.length ? row.pushTokens : null
        );
      } catch (error) {
        const nextAttempts = attempts + 1;

        await doc.ref.set(
          {
            pushAttempts: nextAttempts,
            pushFirstAttemptAt: firstAttemptAt,
            pushLastAttemptAt: Date.now(),
            pushStatus:
              nextAttempts < MAX_PUSH_ATTEMPTS
                ? "RETRY_PENDING"
                : "FAILED",
          },
          { merge: true }
        );

        console.error(
          "Notification retry failed",
          doc.id,
          error
        );
      }
    }
  }
);


// ============================================================
// R5: VERIFIED ATTENDANCE AND POINTS CREDIT
// ============================================================

async function createCredit(checkIn) {
  const eventRef = db
    .collection("events")
    .doc(checkIn.eventId);

  const checkInRef = db
    .collection("checkIns")
    .doc(`${checkIn.eventId}_${checkIn.studentId}`);

  const creditId = `${checkIn.eventId}_${checkIn.studentId}`;

  const creditRef = db
    .collection("pointsEntries")
    .doc(creditId);

  const delayedAlertRef = db
    .collection("pointsProcessingAlerts")
    .doc(creditId);

  const invalidAlertRef = db
    .collection("pointsProcessingAlerts")
    .doc(`invalid_${creditId}`);

  await db.runTransaction(async (tx) => {
    const [
      eventSnap,
      checkInSnap,
      creditSnap,
      delayedAlertSnap,
      invalidAlertSnap,
      flagSnap,
    ] = await Promise.all([
      tx.get(eventRef),
      tx.get(checkInRef),
      tx.get(creditRef),
      tx.get(delayedAlertRef),
      tx.get(invalidAlertRef),
      tx.get(db.collection('attendanceFlags').doc(creditId)),
    ]);

    if (
      !eventSnap.exists ||
      !checkInSnap.exists ||
      checkInSnap.get("status") !== "VERIFIED" ||
      flagSnap.get("status") === "PENDING" ||
      checkInSnap.get("clubId") !== eventSnap.get("clubId") ||
      checkInSnap.get("studentId") !== checkIn.studentId ||
      checkInSnap.get("eventId") !== checkIn.eventId ||
      creditSnap.exists
    ) {
      return;
    }

    const event = eventSnap.data();
    const now = Date.now();
    const points = Number(event.approvedPoints);
    const endTime = Number(event.endTime || 0);

    if (
      event.status !== "APPROVED" ||
      !Number.isFinite(endTime) ||
      endTime <= 0 ||
      endTime > now
    ) {
      return;
    }

    if (!isValidPoints(points)) {
      if (!invalidAlertSnap.exists) {
        tx.create(invalidAlertRef, {
          eventId: checkIn.eventId,
          studentId: checkIn.studentId,
          status: "ERROR",
          warning:
            "Invalid approved points value. No credit was created.",
          invalidPoints: event.approvedPoints ?? null,
          detectedAt: now,
        });
      }

      return;
    }

    tx.create(db.collection("auditLog").doc("credit_" + creditId), {
      actorId: "system", action: "POINTS_CREDITED", targetId: creditId,
      eventId: checkIn.eventId, studentId: checkIn.studentId, points,
      reason: "Verified attendance", timestamp: now, serverCreatedAt: FieldValue.serverTimestamp(),
    });
    tx.create(creditRef, {
      source: "ATTENDANCE", actorId: "system", serverCreatedAt: FieldValue.serverTimestamp(),
      studentId: checkIn.studentId,
      eventId: checkIn.eventId,
      eventTitle: event.title || "Event",
      category: event.category || "Other",
      points,
      status: "CREDITED",
      reason: "Verified attendance",
      createdAt: now,
    });

    if (delayedAlertSnap.exists) {
      tx.set(
        delayedAlertRef,
        {
          status: "RESOLVED",
          resolvedAt: now,
          resolution: "Points credit successfully processed.",
        },
        { merge: true }
      );
    } else if (now - endTime >= DAY_MS) {
      tx.create(delayedAlertRef, {
        eventId: checkIn.eventId,
        studentId: checkIn.studentId,
        status: "RESOLVED",
        warning:
          "Points credit processing took longer than 24 hours.",
        detectedAt: endTime + DAY_MS,
        resolvedAt: now,
        resolution:
          "Credit was processed after the 24-hour threshold.",
      });
    }
  });
}

exports.processVerifiedAttendance = onSchedule(
  {
    schedule: "every 15 minutes",
    region: REGION,
    timeZone: "Asia/Singapore",
  },
  async () => {
    // Process verified check-ins in pages.
    // Deterministic credit IDs and transactions prevent duplicates.

    const pageSize = 500;
    let lastDocument = null;

    while (true) {
      let query = db
        .collection("checkIns")
        .where("status", "==", "VERIFIED")
        .orderBy(FieldPath.documentId())
        .limit(pageSize);

      if (lastDocument) {
        query = query.startAfter(lastDocument);
      }

      const snapshot = await query.get();

      if (snapshot.empty) {
        break;
      }

      for (const checkInDoc of snapshot.docs) {
        try {
          await createCredit(checkInDoc.data());
        } catch (error) {
          console.error(
            "Points credit processing failed",
            checkInDoc.id,
            error
          );

          throw error;
        }
      }

      lastDocument =
        snapshot.docs[snapshot.docs.length - 1];

      if (snapshot.size < pageSize) {
        break;
      }
    }

    const now = Date.now();

    // Flag verified attendance that has not received points
    // within 24 hours after the event ended.

    const verifiedCheckIns = await db
      .collection("checkIns")
      .where("status", "==", "VERIFIED")
      .get();

    for (const checkInDoc of verifiedCheckIns.docs) {
      const checkIn = checkInDoc.data();

      const eventRef = db
        .collection("events")
        .doc(checkIn.eventId);

      const creditRef = db
        .collection("pointsEntries")
        .doc(`${checkIn.eventId}_${checkIn.studentId}`);

      const alertRef = db
        .collection("pointsProcessingAlerts")
        .doc(`${checkIn.eventId}_${checkIn.studentId}`);

      const invalidAlertRef = db
        .collection("pointsProcessingAlerts")
        .doc(`invalid_${checkIn.eventId}_${checkIn.studentId}`);

      await db.runTransaction(async (tx) => {
        const [
          eventSnap,
          creditSnap,
          alertSnap,
          invalidAlertSnap,
        ] = await Promise.all([
          tx.get(eventRef),
          tx.get(creditRef),
          tx.get(alertRef),
          tx.get(invalidAlertRef),
        ]);

        if (
          !eventSnap.exists ||
          creditSnap.exists ||
          invalidAlertSnap.exists
        ) {
          return;
        }

        const event = eventSnap.data();
        const endTime = Number(event.endTime || 0);

        if (
          event.status !== "APPROVED" ||
          !endTime ||
          now - endTime < DAY_MS
        ) {
          return;
        }

        if (alertSnap.exists) return;

        tx.create(alertRef, {
          eventId: checkIn.eventId,
          studentId: checkIn.studentId,
          status: "OPEN",
          warning:
            "Verified attendance has not received points within 24 hours.",
          detectedAt: now,
          eventEndTime: endTime,
        });
      });
    }

    // Mark confirmed bookings as NO_SHOW only after the
    // 72-hour offline synchronisation grace period.

    const bookings = await db
      .collection("bookings")
      .where("status", "==", "CONFIRMED")
      .get();

    for (const bookingDoc of bookings.docs) {
      const booking = bookingDoc.data();

      const eventRef = db
        .collection("events")
        .doc(booking.eventId);

      const checkInRef = db
        .collection("checkIns")
        .doc(`${booking.eventId}_${booking.studentId}`);

      const auditRef = db
        .collection("auditLog")
        .doc();

      await db.runTransaction(async (tx) => {
        const [
          latest,
          eventSnap,
          checkInSnap,
        ] = await Promise.all([
          tx.get(bookingDoc.ref),
          tx.get(eventRef),
          tx.get(checkInRef),
        ]);

        if (
          !latest.exists ||
          latest.get("status") !== "CONFIRMED"
        ) {
          return;
        }

        if (!eventSnap.exists) return;

        const eventEndTime = Number(
          eventSnap.get("endTime") || 0
        );

        if (
          !eventEndTime ||
          eventEndTime + SYNC_GRACE_MS > now
        ) {
          return;
        }

        // Pending or Needs review records also protect
        // the booking from being marked as a no-show.

        if (checkInSnap.exists) return;

        tx.update(bookingDoc.ref, {
          status: "NO_SHOW",
          noShowAt: now,
        });

        tx.create(auditRef, {
          actorId: "system",
          action: "BOOKING_MARKED_NO_SHOW",
          targetId: bookingDoc.id,
          reason:
            "No check-in record was received by the 72-hour sync deadline.",
          timestamp: now,
        });
      });
    }
  }
);

// ============================================================
// R5-S11: GROUPED POINTS CREDIT NOTIFICATIONS
// ============================================================

exports.notifyCreditsInBatches = onSchedule(
  {
    schedule: "every 10 minutes",
    region: REGION,
    timeZone: "Asia/Singapore",
  },
  async () => {
    const now = Date.now();
    const windowEnd = now - 10 * 60 * 1000;
    const windowStart = now - 20 * 60 * 1000;

    const snapshot = await db
      .collection("pointsEntries")
      .where("status", "==", "CREDITED")
      .where("createdAt", ">", windowStart)
      .where("createdAt", "<=", windowEnd)
      .get();

    const groups = new Map();

    for (const doc of snapshot.docs) {
      const row = doc.data();

      const key =
        `${row.studentId}_${Math.floor(
          Number(row.createdAt) / (10 * 60 * 1000)
        )}`;

      if (!groups.has(key)) {
        groups.set(key, []);
      }

      groups.get(key).push({
        id: doc.id,
        ...row,
      });
    }

    for (const [key, credits] of groups) {
      if (credits.length >= 3) {
        const ref = db
          .collection("notifications")
          .doc(`credit_group_${key}`);

        await ref.create({
          userId: credits[0].studentId,
          title: `${credits.length} points credits received`,
          message:
            `${credits.reduce(
              (sum, row) => sum + Number(row.points || 0),
              0
            )} points were credited across ${credits.length} events.`,
          createdAt: now,
          read: false,
          target: "student_points",
        }).catch((error) => {
          if (!isAlreadyExistsError(error)) throw error;
        });
      } else {
        for (const credit of credits) {
          const ref = db
            .collection("notifications")
            .doc(notificationId("credit", credit.id));

          await ref.create({
            userId: credit.studentId,
            title: "Points credited",
            message:
              `${credit.points} points were credited for ${credit.eventTitle || "your event"}.`,
            createdAt: now,
            read: false,
            target: "student_points",
          }).catch((error) => {
            if (!isAlreadyExistsError(error)) throw error;
          });
        }
      }
    }
  }
);

// ============================================================
// EVENT CANCELLATION AND POINT REVERSALS
// ============================================================

exports.reverseCreditsForCancelledEvent = onDocumentUpdated(
  {
    document: "events/{eventId}",
    region: REGION,
  },
  async (change) => {
    const before = change.data.before.data();
    const after = change.data.after.data();

    if (
      before.status === "CANCELLED" ||
      after.status !== "CANCELLED"
    ) {
      return;
    }

    const eventId = change.params.eventId;

    const bookings = await db
      .collection("bookings")
      .where("eventId", "==", eventId)
      .get();

    const noticeBatch = db.batch();

    for (const booking of bookings.docs) {
      const noticeRef = db
        .collection("notifications")
        .doc(`event_cancel_${eventId}_${booking.get("studentId")}`);

      noticeBatch.set(
        noticeRef,
        {
          userId: booking.get("studentId"),
          title: "Event cancelled",
          message:
            `${after.title || "An event you booked"} was cancelled${
              after.cancellationReason
                ? `: ${after.cancellationReason}`
                : "."
            }`,
          createdAt: Date.now(),
          read: false,
          target: "student_my_events",
        },
        { merge: true }
      );
    }

    await noticeBatch.commit();

    const credits = await db
      .collection("pointsEntries")
      .where("eventId", "==", eventId)
      .where("status", "==", "CREDITED")
      .get();

    for (const creditDoc of credits.docs) {
      const creditRef = creditDoc.ref;

      const reversalRef = db
        .collection("pointsEntries")
        .doc(`reversal_${creditDoc.id}`);

      const notificationRef = db
        .collection("notifications")
        .doc(notificationId("reversal", creditDoc.id));

      const auditRef = db
        .collection("auditLog")
        .doc(`event_cancel_${creditDoc.id}`);

      await db.runTransaction(async (tx) => {
        const [credit, reversal] = await Promise.all([
          tx.get(creditRef),
          tx.get(reversalRef),
        ]);

        if (
          !credit.exists ||
          credit.get("status") !== "CREDITED" ||
          reversal.exists
        ) {
          return;
        }

        const row = credit.data();
        const now = Date.now();

        tx.create(reversalRef, {
          studentId: row.studentId,
          eventId: row.eventId,
          eventTitle: row.eventTitle,
          category: row.category || "Other",
          points: row.points,
          status: "REVERSED",
          reason: "Event cancelled",
          createdAt: now,
          reversesEntryId: creditDoc.id,
        });

        tx.create(notificationRef, {
          userId: row.studentId,
          title: "Points reversed",
          message:
            `${row.points} points for ${row.eventTitle} were reversed because the event was cancelled.`,
          createdAt: now,
          read: false,
          target: "student_points",
        });

        tx.create(auditRef, {
          actorId: "system",
          action: "POINTS_REVERSED",
          targetId: creditDoc.id,
          reason: "Event cancelled",
          timestamp: now,
        });
      });
    }
  }
);

// ============================================================
// BOOKING CHANGE NOTIFICATIONS
// ============================================================

exports.notifyBookingChanges = onDocumentUpdated(
  {
    document: "bookings/{bookingId}",
    region: REGION,
  },
  async (change) => {
    const before = change.data.before.data();
    const after = change.data.after.data();

    let title;
    let message;

    if (
      before.status !== "CANCELLED" &&
      after.status === "CANCELLED"
    ) {
      title = "Booking cancelled";
      message = "Your event booking was cancelled.";
    } else if (
      !before.fromWaitlist &&
      after.fromWaitlist &&
      after.status === "CONFIRMED"
    ) {
      title = "Waitlist place confirmed";
      message =
        "A place opened up and your event booking is confirmed.";
    } else {
      return;
    }

    await db
      .collection("notifications")
      .doc(`booking_${change.params.bookingId}_${after.status}`)
      .set(
        {
          userId: after.studentId,
          title,
          message,
          createdAt: Date.now(),
          read: false,
          target: "student_my_events",
        },
        { merge: true }
      );
  }
);

// ============================================================
// R5-S5: ADMIN POINTS REVERSAL
// ============================================================

exports.reversePoints = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const actor = await db
      .collection("users")
      .doc(request.auth.uid)
      .get();

    if (!actor.exists || actor.get("role") !== "ADMIN") {
      throw new HttpsError(
        "permission-denied",
        "Admin access required."
      );
    }

    const { creditId, reason } = request.data || {};

    if (
      typeof creditId !== "string" ||
      !creditId ||
      typeof reason !== "string" ||
      reason.trim().length < 3
    ) {
      throw new HttpsError(
        "invalid-argument",
        "A credit ID and a reason are required."
      );
    }

    const creditRef = db
      .collection("pointsEntries")
      .doc(creditId);

    const reversalRef = db
      .collection("pointsEntries")
      .doc(`reversal_${creditId}`);

    const auditRef = db
      .collection("auditLog")
      .doc();

    const notificationRef = db
      .collection("notifications")
      .doc(notificationId("reversal", creditId));

    await db.runTransaction(async (tx) => {
      const [credit, reversal] = await Promise.all([
        tx.get(creditRef),
        tx.get(reversalRef),
      ]);

      if (
        !credit.exists ||
        credit.get("status") !== "CREDITED"
      ) {
        throw new HttpsError(
          "not-found",
          "Credit not found."
        );
      }

      if (reversal.exists) {
        throw new HttpsError(
          "already-exists",
          "This credit was already reversed."
        );
      }

      const row = credit.data();
      const now = Date.now();

      tx.create(reversalRef, {
        studentId: row.studentId,
        eventId: row.eventId,
        eventTitle: row.eventTitle,
        category: row.category || "Other",
        points: row.points,
        status: "REVERSED",
        reason: reason.trim(),
        createdAt: now,
        reversesEntryId: creditId,
        actorId: request.auth.uid,
      });

      tx.create(notificationRef, {
        userId: row.studentId,
        title: "Points reversed",
        message:
          `${row.points} points for ${row.eventTitle} were reversed: ${reason.trim()}`,
        createdAt: now,
        read: false,
        target: "student_points",
      });

      tx.create(auditRef, {
        actorId: request.auth.uid,
        action: "POINTS_REVERSED",
        targetId: creditId,
        reason: reason.trim(),
        timestamp: now,
      });
    });

    return { reversed: true };
  }
);


// ============================================================
// R5-S15: INVALIDATE ATTENDANCE AND REVERSE ALL CREDITS
// ============================================================

exports.invalidateAttendance = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const admin = await db
      .collection("users")
      .doc(request.auth.uid)
      .get();

    if (!admin.exists || admin.get("role") !== "ADMIN") {
      throw new HttpsError(
        "permission-denied",
        "Admin access required."
      );
    }

    const { eventId, studentId, reason } = request.data || {};

    if (
      typeof eventId !== "string" ||
      !eventId.trim() ||
      typeof studentId !== "string" ||
      !studentId.trim() ||
      typeof reason !== "string" ||
      reason.trim().length < 3
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Event, student, and a reason are required."
      );
    }

    const cleanEventId = eventId.trim();
    const cleanStudentId = studentId.trim();
    const cleanReason = reason.trim();

    const checkInRef = db
      .collection("checkIns")
      .doc(`${cleanEventId}_${cleanStudentId}`);

    const now = Date.now();

    await db.runTransaction(async (tx) => {
      const checkIn = await tx.get(checkInRef);

      if (!checkIn.exists) {
        throw new HttpsError(
          "not-found",
          "Attendance record not found."
        );
      }

      // EX2: Refuse repeated invalidation and show the earlier reversal.
      if (checkIn.get("status") === "REJECTED") {
        const previousReversalsQuery = db
          .collection("pointsEntries")
          .where("eventId", "==", cleanEventId)
          .where("studentId", "==", cleanStudentId)
          .where("status", "==", "REVERSED");

        const previousReversals = await tx.get(
          previousReversalsQuery
        );

        if (!previousReversals.empty) {
          const details = previousReversals.docs
            .map((doc) => {
              const row = doc.data();
              const date = row.createdAt
                ? new Date(Number(row.createdAt)).toLocaleString("en-SG")
                : "Date unavailable";

              return `${Number(row.points || 0)} points reversed on ${date}. Reason: ${row.reason || "No reason recorded"}`;
            })
            .join("; ");

          throw new HttpsError(
            "failed-precondition",
            `This attendance record has already been invalidated. Earlier reversal: ${details}`
          );
        }

        throw new HttpsError(
          "failed-precondition",
          "This attendance record has already been invalidated. No earlier points reversal was found."
        );
      }

      // Retrieve every credited entry for this student and event.
      // This includes normal credits and accepted appeal credits.
      const creditsQuery = db
        .collection("pointsEntries")
        .where("eventId", "==", cleanEventId)
        .where("studentId", "==", cleanStudentId)
        .where("status", "==", "CREDITED");

      const creditsSnapshot = await tx.get(creditsQuery);

      const creditRows = creditsSnapshot.docs.map((doc) => ({
        doc,
        reversalRef: db
          .collection("pointsEntries")
          .doc(`reversal_${doc.id}`),
      }));

      // Read all reversal documents before writing anything.
      const reversalSnapshots = await Promise.all(
        creditRows.map((row) => tx.get(row.reversalRef))
      );

      const appealId = checkIn.get("appealId");

      const appealRef = appealId
        ? db.collection("appeals").doc(appealId)
        : null;

      const appeal = appealRef
        ? await tx.get(appealRef)
        : null;

      // EX1: If there are no credits, the attendance record is still
      // rejected, but no reversal entry is created.
      tx.update(checkInRef, {
        status: "REJECTED",
        reason: cleanReason,
        nextStep:
          "This attendance record was invalidated by the s-CPD admin.",
        decidedBy: request.auth.uid,
        decidedAt: now,
      });

      let reversedCount = 0;

      for (let i = 0; i < creditRows.length; i += 1) {
        const { doc, reversalRef } = creditRows[i];
        const reversal = reversalSnapshots[i];

        // Never create a second reversal for the same credit.
        if (reversal.exists) continue;

        const row = doc.data();

        const notificationRef = db
          .collection("notifications")
          .doc(notificationId("reversal", doc.id));

        // Append a separate reversal entry.
        // The original CREDITED entry is never modified or deleted.
        tx.create(reversalRef, {
          studentId: cleanStudentId,
          eventId: cleanEventId,
          eventTitle: row.eventTitle || "Event",
          category: row.category || "Other",
          points: row.points,
          status: "REVERSED",
          reason: cleanReason,
          createdAt: now,
          reversesEntryId: doc.id,
          actorId: request.auth.uid,
        });

        tx.create(notificationRef, {
          userId: cleanStudentId,
          title: "Points reversed",
          message:
            `${row.points} points for ${row.eventTitle || "your event"} were reversed: ${cleanReason}`,
          createdAt: now,
          read: false,
          target: "student_points",
        });

        reversedCount += 1;
      }

      // EX3: Close a pending appeal linked to this attendance record.
      if (
        appealRef &&
        appeal?.exists &&
        appeal.get("status") === "PENDING"
      ) {
        tx.update(appealRef, {
          status: "DENIED",
          decidedBy: request.auth.uid,
          decidedAt: now,
          decisionReason: cleanReason,
        });

        tx.create(
          db
            .collection("notifications")
            .doc(`appeal_${appealId}_DENIED`),
          {
            userId: cleanStudentId,
            title: "Appeal declined",
            message:
              `Your appeal was closed because the attendance record was invalidated: ${cleanReason}`,
            createdAt: now,
            read: false,
            target: "student_points",
          }
        );
      }

      tx.create(
        db.collection("auditLog").doc(),
        {
          actorId: request.auth.uid,
          action: "ATTENDANCE_INVALIDATED",
          targetId: checkInRef.id,
          reason: cleanReason,
          reversedCreditCount: reversedCount,
          timestamp: now,
        }
      );
    });

    return { invalidated: true };
  }
);

// ============================================================
// R5-S14: ADMIN CORRECTION BEFORE EVENT START
// ============================================================

exports.correctApprovedEventPoints = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const admin = await db
      .collection("users")
      .doc(request.auth.uid)
      .get();

    if (
      !admin.exists ||
      admin.get("role") !== "ADMIN"
    ) {
      throw new HttpsError(
        "permission-denied",
        "Admin access required."
      );
    }

    const {
      eventId,
      approvedPoints,
      reason,
    } = request.data || {};

    if (
      typeof eventId !== "string" ||
      !eventId ||
      !Number.isInteger(approvedPoints) ||
      typeof reason !== "string" ||
      reason.trim().length < 3
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Event, valid points, and a correction reason are required."
      );
    }

    if (!isValidPoints(approvedPoints)) {
      throw new HttpsError(
        "invalid-argument",
        "Approved points must be an integer from 1 to 10."
      );
    }

    const eventRef = db
      .collection("events")
      .doc(eventId);

    const auditRef = db
      .collection("auditLog")
      .doc();

    await db.runTransaction(async (tx) => {
      const event = await tx.get(eventRef);

      if (
        !event.exists ||
        event.get("status") !== "APPROVED"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Only approved events can be corrected."
        );
      }

      if (
        Date.now() >= Number(event.get("startTime") || 0)
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Points cannot be changed after the event starts."
        );
      }

      const requestedPoints = Number(
        event.get("requestedPoints") || 0
      );

      if (
        approvedPoints > requestedPoints
      ) {
        throw new HttpsError(
          "invalid-argument",
          "Points cannot exceed the requested value."
        );
      }

      const previousPoints = event.get("approvedPoints");

      tx.update(eventRef, {
        approvedPoints,
      });

      tx.create(auditRef, {
        actorId: request.auth.uid,
        action: "APPROVED_POINTS_CORRECTED",
        targetId: eventId,
        previousPoints,
        newPoints: approvedPoints,
        reason: reason.trim(),
        timestamp: Date.now(),
      });
    });

    return { corrected: true };
  }
);

// ============================================================
// APPEAL DEADLINE HELPER
// ============================================================

function addWorkingDays(startAt, count) {
  const date = new Date(startAt);
  let added = 0;

  while (added < count) {
    date.setDate(date.getDate() + 1);

    const day = date.getDay();

    if (day !== 0 && day !== 6) {
      added += 1;
    }
  }

  return date.getTime();
}

// ============================================================
// R5-S6: STUDENT SUBMITS APPEAL
// ============================================================

exports.submitAppeal = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const studentId = request.auth.uid;

    const {
      targetType,
      targetId,
      note,
    } = request.data || {};

    if (
      !["ATTENDANCE", "POINTS"].includes(targetType) ||
      typeof targetId !== "string" ||
      !targetId.trim()
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Choose a valid rejected attendance record or reversed points entry."
      );
    }

    if (
      typeof note !== "string" ||
      !note.trim() ||
      note.trim().length > 500
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Add an appeal note of up to 500 characters."
      );
    }

    const targetRef = db
      .collection(
        targetType === "ATTENDANCE"
          ? "checkIns"
          : "pointsEntries"
      )
      .doc(targetId);

    const target = await targetRef.get();

    if (
      !target.exists ||
      target.get("studentId") !== studentId
    ) {
      throw new HttpsError(
        "not-found",
        "Appealable record not found."
      );
    }

    const appealable =
      targetType === "ATTENDANCE"
        ? target.get("status") === "REJECTED"
        : target.get("status") === "REVERSED";

    if (!appealable) {
      throw new HttpsError(
        "failed-precondition",
        "Only rejected attendance or reversed points can be appealed."
      );
    }

    const decisionAt =
      targetType === "ATTENDANCE"
        ? Number(
            target.get("decidedAt") ||
            target.get("submittedAt") ||
            0
          )
        : Number(target.get("createdAt") || 0);

    if (
      !decisionAt ||
      Date.now() > decisionAt + 14 * DAY_MS
    ) {
      throw new HttpsError(
        "deadline-exceeded",
        "The appeal period has ended."
      );
    }

    const id =
      `${targetType}_${targetId}_${studentId}`.replaceAll(
        "/",
        "_"
      );

    const appealRef = db
      .collection("appeals")
      .doc(id);

    const priorAppeal = await appealRef.get();

    if (priorAppeal.exists) {
      return {
        appealId: id,
        status: priorAppeal.get("status"),
        dueAt: priorAppeal.get("dueAt"),
      };
    }

    const eventRef = db
      .collection("events")
      .doc(target.get("eventId"));

    const event = await eventRef.get();

    const appeal = {
      studentId,
      targetType,
      targetId,
      reason: note.trim(),
      status: "PENDING",
      createdAt: Date.now(),
      dueAt: addWorkingDays(Date.now(), 5),
      decidedBy: null,
      decidedAt: null,
      decisionReason: null,
      eventId: target.get("eventId") || "",
      eventTitle:
        event.get("title") ||
        target.get("eventTitle") ||
        "Event",
      points: Number(
        event.get("approvedPoints") ||
        target.get("points") ||
        0
      ),
    };

    await db.runTransaction(async (tx) => {
      const [existing, current] = await Promise.all([
        tx.get(appealRef),
        tx.get(targetRef),
      ]);

      if (existing.exists) {
        throw new HttpsError(
          "already-exists",
          "You have already appealed this record."
        );
      }

      const stillAppealable =
        current.exists &&
        current.get("studentId") === studentId &&
        (
          targetType === "ATTENDANCE"
            ? current.get("status") === "REJECTED"
            : current.get("status") === "REVERSED"
        );

      if (!stillAppealable) {
        throw new HttpsError(
          "failed-precondition",
          "This decision has changed."
        );
      }

      tx.create(appealRef, appeal);

      if (targetType === "ATTENDANCE") {
        tx.update(targetRef, {
          status: "NEEDS_REVIEW",
          reason: "Appeal pending s-CPD admin decision",
          nextStep:
            "The s-CPD admin will review your appeal.",
          appealId: id,
          decidedBy: null,
          decidedAt: null,
        });
      }

      tx.create(
        db.collection("auditLog").doc(),
        {
          actorId: studentId,
          action: "APPEAL_SUBMITTED",
          targetId: id,
          reason: `${targetType} appeal: ${note.trim()}`,
          timestamp: Date.now(),
        }
      );
    });

    return {
      appealId: id,
      status: "PENDING",
      dueAt: appeal.dueAt,
    };
  }
);

// ============================================================
// R5-S6: ADMIN RESOLVES APPEAL
// ============================================================

exports.resolveAppeal = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const adminId = request.auth.uid;

    const admin = await db
      .collection("users")
      .doc(adminId)
      .get();

    if (
      !admin.exists ||
      admin.get("role") !== "ADMIN"
    ) {
      throw new HttpsError(
        "permission-denied",
        "Admin access required."
      );
    }

    const {
      appealId,
      grant,
      reason,
    } = request.data || {};

    if (
      typeof appealId !== "string" ||
      typeof grant !== "boolean" ||
      typeof reason !== "string" ||
      reason.trim().length < 3
    ) {
      throw new HttpsError(
        "invalid-argument",
        "A decision and reason are required."
      );
    }

    const appealRef = db
      .collection("appeals")
      .doc(appealId);

    const appeal = await appealRef.get();

    if (
      !appeal.exists ||
      appeal.get("status") !== "PENDING"
    ) {
      throw new HttpsError(
        "failed-precondition",
        "This appeal is no longer pending."
      );
    }

    const row = appeal.data();
    const now = Date.now();

    const decisionStatus = grant
      ? "GRANTED"
      : "DENIED";

    const decisionNotificationRef = db
      .collection("notifications")
      .doc(`appeal_${appealId}_${decisionStatus}`);

    const auditRef = db
      .collection("auditLog")
      .doc();

    await db.runTransaction(async (tx) => {
      const latest = await tx.get(appealRef);

      if (
        !latest.exists ||
        latest.get("status") !== "PENDING"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "This appeal was already decided."
        );
      }

      let targetRef;
      let originalCreditRef;
      let eventRef;

      if (row.targetType === "ATTENDANCE") {
        targetRef = db
          .collection("checkIns")
          .doc(row.targetId);

        eventRef = db
          .collection("events")
          .doc(row.eventId);

        originalCreditRef = db
          .collection("pointsEntries")
          .doc(`${row.eventId}_${row.studentId}`);
      } else {
        targetRef = db
          .collection("pointsEntries")
          .doc(row.targetId);

        originalCreditRef = db
          .collection("pointsEntries")
          .doc(
            targetRef.id.replace(/^reversal_/, "")
          );
      }

      const reads = [tx.get(targetRef)];

      if (eventRef) {
        reads.push(tx.get(eventRef));
      }

      if (originalCreditRef) {
        reads.push(tx.get(originalCreditRef));
      }

      const results = await Promise.all(reads);

      const target = results[0];

      const eventSnap = eventRef
        ? results[1]
        : null;

      const originalCredit = originalCreditRef
        ? results[results.length - 1]
        : null;

      if (!target.exists) {
        throw new HttpsError(
          "not-found",
          "Appealed record no longer exists."
        );
      }

      if (
        row.targetType === "ATTENDANCE" &&
        target.get("status") !== "NEEDS_REVIEW"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "The attendance record is no longer awaiting appeal review."
        );
      }

      if (
        row.targetType === "POINTS" &&
        target.get("status") !== "REVERSED"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "The points entry is no longer appealable."
        );
      }

      if (grant && row.targetType === "ATTENDANCE") {
        if (
          !eventSnap?.exists ||
          eventSnap.get("status") === "CANCELLED"
        ) {
          throw new HttpsError(
            "failed-precondition",
            "A cancelled event cannot receive points."
          );
        }

        const points = Number(
          eventSnap.get("approvedPoints")
        );

        if (!isValidPoints(points)) {
          throw new HttpsError(
            "failed-precondition",
            "The event has an invalid approved points value. No credit can be granted."
          );
        }

        tx.update(targetRef, {
          status: "VERIFIED",
          reason: "Appeal accepted by s-CPD admin",
          nextStep: null,
          decidedBy: adminId,
          decidedAt: now,
        });

        const endTime = Number(
          eventSnap.get("endTime") || 0
        );

        if (endTime <= now && !originalCredit?.exists) {
          tx.create(originalCreditRef, {
            studentId: row.studentId,
            eventId: row.eventId,
            eventTitle:
              eventSnap.get("title") ||
              row.eventTitle ||
              "Event",
            category:
              eventSnap.get("category") || "Other",
            points,
            status: "CREDITED",
            reason:
              "Appeal accepted: " + reason.trim(),
            createdAt: now,
            appealId,
          });
        }
      } else if (
        grant &&
        row.targetType === "POINTS"
      ) {
        if (
          !originalCredit?.exists ||
          originalCredit.get("status") !== "CREDITED"
        ) {
          throw new HttpsError(
            "not-found",
            "The original credit is missing."
          );
        }

        const credit = originalCredit.data();
        const points = Number(
          credit.points || row.points || 0
        );

        if (!isValidPoints(points)) {
          throw new HttpsError(
            "failed-precondition",
            "The original credit has an invalid points value."
          );
        }

        const appealCreditRef = db
          .collection("pointsEntries")
          .doc(`appeal_credit_${appealId}`);

        const existingAppealCredit = await tx.get(
          appealCreditRef
        );

        if (existingAppealCredit.exists) {
          throw new HttpsError(
            "already-exists",
            "An appeal credit already exists."
          );
        }

        tx.create(appealCreditRef, {
          studentId: row.studentId,
          eventId: credit.eventId,
          eventTitle:
            credit.eventTitle ||
            row.eventTitle ||
            "Event",
          category: credit.category || "Other",
          points,
          status: "CREDITED",
          reason:
            "Appeal accepted: " + reason.trim(),
          createdAt: now,
          appealId,
        });
      } else if (
        row.targetType === "ATTENDANCE"
      ) {
        tx.update(targetRef, {
          status: "REJECTED",
          reason: reason.trim(),
          nextStep: "This appeal decision is final.",
          decidedBy: adminId,
          decidedAt: now,
        });
      }

      tx.update(appealRef, {
        status: decisionStatus,
        decidedBy: adminId,
        decidedAt: now,
        decisionReason: reason.trim(),
      });

      tx.create(decisionNotificationRef, {
        userId: row.studentId,
        title: grant
          ? "Appeal accepted"
          : "Appeal declined",
        message: grant
          ? `${row.points} points for ${row.eventTitle || "your event"} were approved: ${reason.trim()}`
          : `Your appeal was declined: ${reason.trim()}`,
        createdAt: now,
        read: false,
        target: "student_points",
      });

      tx.create(auditRef, {
        actorId: adminId,
        action: grant
          ? "APPEAL_GRANTED"
          : "APPEAL_DENIED",
        targetId: appealId,
        reason: reason.trim(),
        timestamp: now,
      });
    });

    return { status: decisionStatus };
  }
);

// ============================================================
// MISSING CHECK-IN CLAIM
// ============================================================

exports.submitMissingCheckInClaim = onCall(
  { region: REGION },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in required.");
    }

    const studentId = request.auth.uid;

    const { eventId, note } = request.data || {};

    if (
      typeof eventId !== "string" ||
      !eventId.trim()
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Choose an event."
      );
    }

    const eventRef = db
      .collection("events")
      .doc(eventId);

    const event = await eventRef.get();

    if (
      !event.exists ||
      Number(event.get("endTime") || 0) + 7 * DAY_MS <
        Date.now()
    ) {
      throw new HttpsError(
        "deadline-exceeded",
        "The claim period has ended. Contact the s-CPD office."
      );
    }

    const checkInRef = db
      .collection("checkIns")
      .doc(`${eventId}_${studentId}`);

    const bookingRef = db
      .collection("bookings")
      .doc(`${eventId}_${studentId}`);

    const [
      oldRecord,
      booking,
      user,
    ] = await Promise.all([
      checkInRef.get(),
      bookingRef.get(),
      db.collection("users").doc(studentId).get(),
    ]);

    if (
      !user.exists ||
      !["STUDENT", "Student"].includes(user.get("role"))
    ) {
      throw new HttpsError(
        "permission-denied",
        "Student access required."
      );
    }

    if (oldRecord.exists) {
      throw new HttpsError(
        "already-exists",
        "A check-in or claim already exists for this event."
      );
    }

    const thirtyDaysAgo = Date.now() - 30 * DAY_MS;

    const recentActorAudits = await db
      .collection("auditLog")
      .where("actorId", "==", studentId)
      .get();

    const recentClaims = recentActorAudits.docs.filter(
      (doc) =>
        doc.get("action") === "MISSING_CHECK_IN_CLAIM" &&
        Number(doc.get("timestamp") || 0) >= thirtyDaysAgo
    ).length;

    const shouldFlag = recentClaims >= 5;

    const hasConfirmedBooking =
      booking.exists &&
      booking.get("status") === "CONFIRMED";

    const name = user.get("name") || "Student";

    const claim = {
      eventId,
      clubId: event.get("clubId") || "",
      studentId,
      studentName: name,
      deviceId: user.get("deviceId") || "",
      method: "MANUAL",
      online: true,
      submittedAt: Date.now(),
      serverSubmittedAt: FieldValue.serverTimestamp(),
      status: "NEEDS_REVIEW",
      reason: hasConfirmedBooking
        ? "Missing check-in claim"
        : "Missing check-in claim · No booking",
      nextStep:
        "The club organiser will review your claim.",
      decidedBy: null,
      decidedAt: null,
      manualReason: String(
        note || "Missing check-in claim"
      ).slice(0, 500),
      signature: null,
      keyId: null,
    };

    await db.runTransaction(async (tx) => {
      const latestCheckIn = await tx.get(checkInRef);

      if (latestCheckIn.exists) {
        throw new HttpsError(
          "already-exists",
          "A check-in or claim already exists for this event."
        );
      }

      tx.create(checkInRef, claim);

      tx.create(
        db.collection("auditLog").doc(),
        {
          actorId: studentId,
          action: "MISSING_CHECK_IN_CLAIM",
          targetId: checkInRef.id,
          reason: hasConfirmedBooking
            ? "Missing check-in claim"
            : "Missing check-in claim; no booking",
          timestamp: Date.now(),
        }
      );

      if (shouldFlag) {
        tx.update(
          db.collection("users").doc(studentId),
          { flaggedForReview: true }
        );

        tx.create(
          db.collection("auditLog").doc(),
          {
            actorId: studentId,
            action: "MISSING_CLAIM_LIMIT_EXCEEDED",
            targetId: studentId,
            reason:
              "More than five missing check-in claims submitted in 30 days.",
            timestamp: Date.now(),
          }
        );
      }
    });

    return { status: "NEEDS_REVIEW" };
  }
);

// ============================================================
// RESTORE NO-SHOW AFTER AN APPROVED CLAIM
// ============================================================

exports.restoreNoShowOnVerifiedClaim = onDocumentUpdated(
  {
    document: "checkIns/{checkInId}",
    region: REGION,
  },
  async (event) => {
    const before = event.data.before.data();
    const after = event.data.after.data();

    if (
      before.status === "VERIFIED" ||
      after.status !== "VERIFIED" ||
      after.reason !== "Approved by the organiser"
    ) {
      return;
    }

    const bookingRef = db
      .collection("bookings")
      .doc(`${after.eventId}_${after.studentId}`);

    const auditRef = db
      .collection("auditLog")
      .doc();

    await db.runTransaction(async (tx) => {
      const booking = await tx.get(bookingRef);

      if (
        booking.exists &&
        booking.get("status") === "NO_SHOW"
      ) {
        tx.update(bookingRef, {
          status: "CONFIRMED",
          noShowAt: FieldValue.delete(),
        });

        tx.create(auditRef, {
          actorId: after.decidedBy || "system",
          action: "NO_SHOW_REMOVED_AFTER_CLAIM",
          targetId: bookingRef.id,
          reason: "Missing check-in claim approved",
          timestamp: Date.now(),
        });
      }
    });
  }
);
// ============================================================
// R5-S17: NOTIFY CLUB ORGANISERS ABOUT EVENT STATUS CHANGES
// ============================================================

exports.notifyClubEventStatusChanges = onDocumentUpdated(
  {
    document: "events/{eventId}",
    region: REGION,
  },
  async (event) => {
    const before = event.data.before.data();
    const after = event.data.after.data();

    // Only notify when the event status actually changes.
    if (!before || !after || before.status === after.status) {
      return;
    }

    const status = String(after.status || "").toUpperCase();

    const statusMessages = {
      APPROVED: {
        title: "Event approved",
        message: `Your event "${after.title || "Untitled event"}" has been approved.`,
      },
      REJECTED: {
        title: "Event rejected",
        message: `Your event "${after.title || "Untitled event"}" was rejected.${
          after.rejectionReason
            ? ` Reason: ${after.rejectionReason}`
            : ""
        }`,
      },
      EXPIRED: {
        title: "Event expired",
        message: `Your event "${after.title || "Untitled event"}" has expired.`,
      },
      CANCELLED: {
        title: "Event cancelled",
        message: `Your event "${after.title || "Untitled event"}" was cancelled.${
          after.cancellationReason
            ? ` Reason: ${after.cancellationReason}`
            : ""
        }`,
      },
    };

    const notification = statusMessages[status];

    // Ignore status changes that do not require an organiser notification.
    if (!notification || !after.clubId) {
      return;
    }

    // clubId is not the Firebase Auth UID.
    // Find the actual club user documents.
    const clubUsers = await db
      .collection("users")
      .where("clubId", "==", after.clubId)
      .get();

    const batch = db.batch();
    let notificationCount = 0;

    for (const userDoc of clubUsers.docs) {
      if (
        String(userDoc.get("role") || "").toUpperCase() !== "CLUB"
      ) {
        continue;
      }

      // Deterministic ID prevents duplicate notifications on trigger retries.
      const notificationRef = db
        .collection("notifications")
        .doc(
          `event_status_${event.params.eventId}_${status}_${userDoc.id}`
        );

      batch.set(
        notificationRef,
        {
          userId: userDoc.id,
          title: notification.title,
          message: notification.message,
          createdAt: Date.now(),
          read: false,
          target: "club_my_events",
        },
        { merge: true }
      );

      notificationCount++;
    }

    if (notificationCount > 0) {
      await batch.commit();
    }
  }
);
// ============================================================
// R5-S17 EX4: NOTIFY STUDENTS WHEN CHECK-IN WINDOW OPENS
// ============================================================

exports.notifyCheckInWindowOpened = onSchedule(
  {
    schedule: "every 1 minutes",
    region: REGION,
    timeZone: "Asia/Singapore",
  },
  async () => {
    const now = Date.now();
    const notificationWindowMs = 5 * 60 * 1000;

    // Find approved events whose check-in window has just opened.
    const events = await db
      .collection("events")
      .where("status", "==", "APPROVED")
      .where("startTime", ">", now - notificationWindowMs)
      .where("startTime", "<=", now)
      .get();

    for (const eventDoc of events.docs) {
      const event = eventDoc.data();

      if (Number(event.endTime || 0) <= now) {
        continue;
      }

      // Only students with confirmed bookings receive the alert.
      const bookings = await db
        .collection("bookings")
        .where("eventId", "==", eventDoc.id)
        .where("status", "==", "CONFIRMED")
        .get();

      for (const bookingDoc of bookings.docs) {
        const studentId = bookingDoc.get("studentId");

        if (!studentId) continue;

        // Deterministic ID prevents duplicate alerts on scheduler retries.
        const notificationRef = db
          .collection("notifications")
          .doc(`checkin_open_${eventDoc.id}_${studentId}`);

        await db.runTransaction(async (tx) => {
          const existing = await tx.get(notificationRef);

          if (existing.exists) return;

          tx.create(notificationRef, {
            userId: studentId,
            title: "Check-in is now open",
            message: `Check-in is now open for "${event.title || "your event"}".`,
            createdAt: Date.now(),
            read: false,
            target: "student_my_events",
          });
        });
      }
    }
  }
);


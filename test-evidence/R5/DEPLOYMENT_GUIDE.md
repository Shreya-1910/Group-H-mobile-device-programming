# R5 Emulator and Team Firebase Integration Guide

No Rules/index deployment or live cloud R5 test is recorded. This guide does not authorize publishing. Remain on Spark; do not deploy Functions or change billing.

## Emulator testing

Run Rules tests from rules-tests using the isolated project demo-scpd-r5 configured in firebase.emulator.json/package.json. Never retarget emulator tests to production scpd-group08.

## Android emulator

Gradle emulator wiring is opt-in in app/build.gradle.kts. Confirm Auth/Firestore endpoints before install; do not distribute an emulator APK as production. Each AVD needs a local Auth user plus Firestore users/{uid} role/status/club profile. Student 1 role lookup failed on AVD 2, so fix seeding before cross-device testing.

## Before team project integration

1. Confirm group devices use the same Firebase Android app and Firestore database.
2. Review firestore.rules against backup, shared schema, R1-R4 access and tests; resolve expression warnings without weakening security.
3. Review firestore.indexes.json against queries.
4. Resolve callable dependency: functions/index.js and CheckInClaimRepository remain; no Functions deployed.
5. Verify Auth profiles and correct roles/club IDs; prevent client role self-assignment.
6. Use synthetic data/test accounts; verify Firestore readbacks and real two-device listeners.
7. Obtain team approval before publishing Rules/indexes. No publish occurred here.

Do not put service account keys in the app. No production data mutation or billing change is part of this work.

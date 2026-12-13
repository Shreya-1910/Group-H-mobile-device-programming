
package com.mdpgroup08.scpd

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.mdpgroup08.scpd.reminders.ReminderNotifier
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions

class ScpdApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()

        // When the explicit Gradle property is enabled, every Firebase client is
        // pointed at local emulators before repositories are created. This keeps
        // emulator builds from accidentally touching the configured live project.
        if (BuildConfig.USE_FIREBASE_EMULATORS) {
            FirebaseAuth.getInstance().useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, 9198)
            FirebaseFirestore.getInstance().useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, BuildConfig.FIRESTORE_EMULATOR_PORT)
            FirebaseFunctions.getInstance("asia-southeast1").useEmulator(BuildConfig.FIREBASE_EMULATOR_HOST, 5101)
        }

        container = AppContainer(this)

        ReminderNotifier.ensureChannel(this)

        // Test Room database creation and access.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                container.checkInDao.getPending("__room_test__")
                android.util.Log.d("ROOM_TEST", "Room database read successful")
            } catch (e: Exception) {
                android.util.Log.e("ROOM_TEST", "Room database test failed", e)
            }
        }
    }
}


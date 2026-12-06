package com.mdpgroup08.scpd.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.AccountStatus
import com.mdpgroup08.scpd.data.repository.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.mdpgroup08.scpd.data.local.CheckInSyncScheduler
import com.mdpgroup08.scpd.data.repository.CheckInRepository

/** Handles logging out, so the navigation code never calls Firebase directly. */
class SessionViewModel(
    private val authRepository: AuthRepository,
    private val appDatabase: com.mdpgroup08.scpd.data.local.AppDatabase,
    private val context: Context
) : ViewModel() {
    private val _isDeactivated = MutableStateFlow(false)
    val isDeactivated: StateFlow<Boolean> = _isDeactivated.asStateFlow()
    private val _reauthAccountId = MutableStateFlow<String?>(null)
    val reauthAccountId: StateFlow<String?> = _reauthAccountId.asStateFlow()

    init {
        monitorAccountStatus()
        monitorCheckInSession()
    }

    private fun monitorCheckInSession() {
        viewModelScope.launch {
            val prefs = context.getSharedPreferences(CheckInRepository.SESSION_PREFS, Context.MODE_PRIVATE)
            while (true) {
                _reauthAccountId.value = prefs.getString(CheckInRepository.REAUTH_ACCOUNT, null)
                delay(2_000)
            }
        }
    }

    /** Called after credentials are re-entered; queued records remain in Room for the worker. */
    fun onSignedIn() {
        context.getSharedPreferences(CheckInRepository.SESSION_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(CheckInRepository.REAUTH_ACCOUNT)
            .remove(CheckInRepository.SESSION_EXPIRED_SINCE)
            .apply()
        _reauthAccountId.value = null
        CheckInSyncScheduler.enqueue(context)
    }

    private fun monitorAccountStatus() {
        viewModelScope.launch {
            while (true) {
                delay(5 * 60 * 1000L) // Poll every 5 minutes (R6-S11 AC1)
                try {
                    val user = authRepository.currentUser()
                    if (user?.accountStatus == AccountStatus.DEACTIVATED.name) {
                        _isDeactivated.value = true
                    }
                } catch (e: Exception) {
                    // Ignore offline errors
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            try {
                // R6-S12 AC1 & EX3: Clear safe local data before signing out
                appDatabase.checkInDao().clearSyncedRecords()
                
                // Clear any session-specific shared preferences if needed here
                context.getSharedPreferences(CheckInRepository.SESSION_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
            } catch (e: Exception) {
                // Ignore any DB issues, we must sign out regardless
            } finally {
                authRepository.signOut()
            }
        }
    }
}

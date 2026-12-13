package com.mdpgroup08.scpd.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mdpgroup08.scpd.data.model.UserRole
import com.mdpgroup08.scpd.data.repository.AuthRepository
import com.mdpgroup08.scpd.data.repository.SignInError
import com.mdpgroup08.scpd.data.repository.SignInException
import com.mdpgroup08.scpd.data.repository.CheckInRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the login screen needs to draw itself. */
data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    /** True while checking someone is already signed in, when the app starts. */
    val isCheckingSession: Boolean = true,
    val errorMessage: String? = null,
    /** Set when sign-in succeeds; the screen then moves to that role's tabs. */
    val signedInRole: UserRole? = null,
    val forgotPasswordEmail: String = "",
    val showForgotDialog: Boolean = false,
    val forgotMessage: String? = null
) {
    /** The Log in button only works when both fields are filled and nothing is loading. */
    val canSubmit: Boolean
        get() = email.isNotBlank() && password.isNotBlank() && !isLoading
    
    val canResetPassword: Boolean
        get() = forgotPasswordEmail.isNotBlank() && !isLoading
}


class LoginViewModel(
    private val authRepository: AuthRepository,
    private val checkInRepository: CheckInRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        // If the user is already signed in, skip the login screen
        viewModelScope.launch {
            val role = try {
                kotlinx.coroutines.withTimeoutOrNull(10000L) {
                    authRepository.currentUserRole()?.also {
                        authRepository.currentUserId()?.let { id ->
                            checkInRepository?.onAuthenticated(id, System.currentTimeMillis())
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val message = if (role == null && authRepository.currentUserId() != null)
                "Could not restore your session. Check your connection and sign in again." else null
            _uiState.update { it.copy(isCheckingSession = false, signedInRole = role, errorMessage = message) }
        }
    }

    fun onEmailChange(value: String) =
        _uiState.update { it.copy(email = value, errorMessage = null) }

    fun onPasswordChange(value: String) =
        _uiState.update { it.copy(password = value, errorMessage = null) }

    fun onForgotPasswordEmailChange(value: String) =
        _uiState.update { it.copy(forgotPasswordEmail = value, forgotMessage = null) }

    fun showForgotPasswordDialog() =
        _uiState.update { it.copy(showForgotDialog = true, forgotPasswordEmail = it.email, forgotMessage = null) }

    fun dismissForgotPasswordDialog() =
        _uiState.update { it.copy(showForgotDialog = false, forgotMessage = null) }

    fun signIn() {
        val state = _uiState.value
        if (!state.canSubmit) return

        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val role = kotlinx.coroutines.withTimeoutOrNull(25000L) {
                    authRepository.signIn(state.email, state.password)
                } ?: throw SignInException(SignInError.NO_CONNECTION)
                authRepository.currentUserId()?.let { checkInRepository?.onAuthenticated(it, System.currentTimeMillis()) }
                _uiState.update { it.copy(isLoading = false, signedInRole = role) }
            } catch (e: SignInException) {
                _uiState.update { it.copy(isLoading = false, errorMessage = messageFor(e.error)) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, errorMessage = messageFor(SignInError.UNKNOWN)) }
            }
        }
    }

    fun resetPassword() {
        val state = _uiState.value
        if (!state.canResetPassword) return
        
        _uiState.update { it.copy(isLoading = true, forgotMessage = null) }
        viewModelScope.launch {
            try {
                authRepository.sendPasswordResetEmail(state.forgotPasswordEmail)
                _uiState.update { 
                    it.copy(
                        isLoading = false,
                        showForgotDialog = false,
                        forgotMessage = "If the email is registered, a password reset link has been sent."
                    ) 
                }
            } catch (e: SignInException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        forgotMessage = messageFor(e.error)
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        forgotMessage = "Failed to send reset email. Try again later."
                    )
                }
            }
        }
    }

    companion object {
        /** Messages shown to the user (wording from R6-S1). */
        fun messageFor(error: SignInError): String = when (error) {
            SignInError.WRONG_CREDENTIALS -> "The email or password is incorrect" // EX1 generic error
            SignInError.BLOCKED_15_MINS -> "Too many wrong attempts. You are blocked for 15 minutes." // AC2 requirement
            SignInError.RESET_BLOCKED_1_HOUR -> "Too many reset requests. Please wait 1 hour." // R6-S3 EX3
            SignInError.TOO_MANY_ATTEMPTS -> "Too many attempts. Please wait a few minutes and try again."
            SignInError.NO_CONNECTION -> "No internet connection. Check your connection and try again."
            SignInError.UNVERIFIED_EMAIL -> "Please verify your email first."
            SignInError.NO_ROLE -> "This account has no role yet. Please contact the s-CPD office."
            SignInError.ACCOUNT_DEACTIVATED -> "This account has been deactivated."
            SignInError.UNKNOWN -> "Something went wrong. Please try again."
        }
    }
}

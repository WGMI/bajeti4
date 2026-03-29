package com.example.bajeti

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.errorMessage
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import com.clerk.api.signup.SignUp
import com.clerk.api.signup.attemptVerification
import com.clerk.api.signup.prepareVerification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SignUpViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<SignUpUiState>(SignUpUiState.SignedOut)
    val uiState = _uiState.asStateFlow()

    fun signUp(email: String, password: String) {
        viewModelScope.launch {
            try {
                SignUp.create(
                    SignUp.CreateParams.Standard(
                        emailAddress = email,
                        password = password
                    )
                )
                    .onSuccess {
                        if (it.status == SignUp.Status.COMPLETE) {
                            _uiState.value = SignUpUiState.Success
                        } else {
                            _uiState.value = SignUpUiState.NeedsVerification
                            it.prepareVerification(SignUp.PrepareVerificationParams.Strategy.EmailCode())
                        }
                    }
                    .onFailure {
                        Log.e("SignUpViewModel", it.errorMessage, it.throwable)
                        _uiState.value = SignUpUiState.Error(it.errorMessage)
                    }
            } catch (t: Throwable) {
                Log.e("SignUpViewModel", "Sign up failed", t)
                val message = if (t.message?.contains("not configured", ignoreCase = true) == true) {
                    "Authentication is not configured. Add CLERK_PUBLISHABLE_KEY in gradle.properties."
                } else {
                    "Sign up failed. Please try again."
                }
                _uiState.value = SignUpUiState.Error(message)
            }
        }
    }

    fun verify(code: String) {
        val inProgressSignUp = try {
            Clerk.auth.currentSignUp
        } catch (t: Throwable) {
            Log.e("SignUpViewModel", "Verification failed", t)
            _uiState.value = SignUpUiState.Error("Authentication is not configured.")
            null
        } ?: return
        viewModelScope.launch {
            inProgressSignUp.attemptVerification(
                SignUp.AttemptVerificationParams.EmailCode(code)
            )
                .onSuccess { _uiState.value = SignUpUiState.Success }
                .onFailure {
                    Log.e("SignUpViewModel", it.errorMessage, it.throwable)
                    _uiState.value = SignUpUiState.Error(it.errorMessage)
                }
        }
    }

    sealed interface SignUpUiState {
        data object SignedOut : SignUpUiState
        data object Success : SignUpUiState
        data object NeedsVerification : SignUpUiState
        data class Error(val message: String) : SignUpUiState
    }
}

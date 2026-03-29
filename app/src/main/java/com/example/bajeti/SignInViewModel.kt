package com.example.bajeti

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clerk.api.network.serialization.errorMessage
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import com.clerk.api.signin.SignIn
import com.clerk.api.sso.OAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SignInViewModel : ViewModel() {

    private val _uiState = MutableStateFlow<SignInUiState>(SignInUiState.Idle)
    val uiState = _uiState.asStateFlow()

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            try {
                SignIn.create(
                    SignIn.CreateParams.Strategy.Password(
                        identifier = email,
                        password = password
                    )
                )
                    .onSuccess { _uiState.value = SignInUiState.Success }
                    .onFailure { _uiState.value = SignInUiState.Error("Sign in failed. Check email and password.") }
            } catch (t: Throwable) {
                Log.e("SignInViewModel", "Sign in failed", t)
                _uiState.value = SignInUiState.Error("Sign in failed. Please try again.")
            }
        }
    }

    fun signInWithGoogle() {
        viewModelScope.launch {
            try {
                SignIn.authenticateWithRedirect(
                    SignIn.AuthenticateWithRedirectParams.OAuth(
                        provider = OAuthProvider.GOOGLE,
                        redirectUrl = "clerk://${BuildConfig.APPLICATION_ID}.callback"
                    )
                )
                    .onSuccess { _uiState.value = SignInUiState.Success }
                    .onFailure { _uiState.value = SignInUiState.Error(it.errorMessage) }
            } catch (t: Throwable) {
                Log.e("SignInViewModel", "Google sign in failed", t)
                _uiState.value = SignInUiState.Error("Google sign in failed. Please try again.")
            }
        }
    }

    sealed interface SignInUiState {
        data object Idle : SignInUiState
        data class Error(val message: String) : SignInUiState
        data object Success : SignInUiState
    }
}

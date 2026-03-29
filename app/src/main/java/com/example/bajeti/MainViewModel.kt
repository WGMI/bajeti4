package com.example.bajeti

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.errorMessage
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MainViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading)
    val uiState = _uiState.asStateFlow()

    init {
        // If Clerk never initializes (e.g. missing/invalid key) or is slow, stop showing loading
        // after 5 seconds so the user can see the sign-in screen.
        val timeoutJob: Job = viewModelScope.launch {
            delay(5000)
            if (_uiState.value == MainUiState.Loading) {
                _uiState.value = MainUiState.SignedOut
            }
        }
        viewModelScope.launch {
            combine(Clerk.isInitialized, Clerk.userFlow) { isInitialized, user ->
                when {
                    !isInitialized -> MainUiState.Loading
                    user != null -> MainUiState.SignedIn
                    else -> MainUiState.SignedOut
                }
            }.collect { newState ->
                _uiState.value = newState
                if (newState != MainUiState.Loading) {
                    timeoutJob.cancel()
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            Clerk.auth.signOut()
                .onSuccess { _uiState.value = MainUiState.SignedOut }
                .onFailure {
                    Log.e("MainViewModel", it.errorMessage, it.throwable)
                }
        }
    }
}

sealed interface MainUiState {
    data object Loading : MainUiState
    data object SignedIn : MainUiState
    data object SignedOut : MainUiState
}

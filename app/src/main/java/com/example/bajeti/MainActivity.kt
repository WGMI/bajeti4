package com.example.bajeti

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.bajeti.ui.theme.BajetiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BajetiTheme {
                val viewModel: MainViewModel by viewModels()
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                when (state) {
                    MainUiState.Loading -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                    MainUiState.SignedOut -> SignInOrUpView(modifier = Modifier.fillMaxSize())
                    MainUiState.SignedIn -> BajetiTheme(darkTheme = false) {
                        WebViewMainScreen(
                            onSignOut = { viewModel.signOut() },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

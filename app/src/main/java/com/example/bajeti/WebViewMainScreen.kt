package com.example.bajeti

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

private const val WEB_APP_URL = "https://bajeti-v2.vercel.app"

private enum class WebShellTab(val label: String) {
    Web("App"),
    SmsSettings("SMS settings")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebViewMainScreen(
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(WebShellTab.Web) }
    var watchedSenders by remember { mutableStateOf(loadWatchedSenders(context)) }

    LaunchedEffect(Unit) {
        watchedSenders = loadWatchedSenders(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        CenterAlignedTopAppBar(
            title = { Text("Bajeti") },
            actions = {
                TextButton(
                    onClick = {
                        ClerkWebViewBridge.clearSessionCookies(WEB_APP_URL)
                        onSignOut()
                    }
                ) {
                    Text("Sign out")
                }
            }
        )
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            WebShellTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = { Text(tab.label) }
                )
            }
        }
        when (selectedTab) {
            WebShellTab.Web -> BajetiWebView(
                url = WEB_APP_URL,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
            WebShellTab.SmsSettings -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                SmsImportTabContent(
                    watchedSenders = watchedSenders,
                    onAddSender = { sender ->
                        val normalized = sender.trim()
                        if (normalized.isBlank()) return@SmsImportTabContent
                        watchedSenders = (watchedSenders + normalized)
                            .distinctBy { it.lowercase() }
                            .sorted()
                        saveWatchedSenders(context, watchedSenders)
                        HomeScreenWidgetProvider.updateAllWidgets(context)
                    },
                    onRemoveSender = { sender ->
                        watchedSenders = watchedSenders.filterNot { it == sender }
                        saveWatchedSenders(context, watchedSenders)
                        HomeScreenWidgetProvider.updateAllWidgets(context)
                    }
                )
            }
        }
    }
}

@Composable
private fun BajetiWebView(
    url: String,
    modifier: Modifier = Modifier
) {
    val activity = LocalContext.current as ComponentActivity
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                webViewClient = WebViewClient()
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                activity.lifecycleScope.launch {
                    ClerkWebViewBridge.prepareAndLoadWebApp(webView = this@apply, baseUrl = url)
                }
            }
        },
        modifier = modifier.fillMaxSize()
    )
}

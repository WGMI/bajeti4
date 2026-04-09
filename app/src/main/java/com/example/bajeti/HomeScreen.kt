package com.example.bajeti

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import com.clerk.api.session.fetchToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private const val BASE_URL = "https://bajeti-v2.vercel.app"
private const val HOME_TAG = "BajetiHome"

private data class SummaryPeriod(
    val month: String,
    val startDate: String,
    val endDateExclusive: String
)

private data class SummaryBlock(
    val income: Double,
    val expenses: Double,
    val balance: Double,
    val transactionsCount: Int
)

private data class SummaryTrendItem(
    val month: String,
    val income: Double,
    val expenses: Double,
    val balance: Double
)

private data class ExpenseByCategory(
    val categoryId: String,
    val categoryName: String,
    val amount: Double
)

private data class SummaryResponse(
    val period: SummaryPeriod,
    val currentMonth: SummaryBlock,
    val allTime: SummaryBlock,
    val trend: List<SummaryTrendItem>,
    val expenseByCategory: List<ExpenseByCategory>
)

private data class SettingsOptions(
    val currency: List<String>,
    val dateFormat: List<String>,
    val firstDayOfWeek: List<String>,
    val theme: List<String>
)

private data class OnboardingPrefs(
    val currency: String,
    val budgetPeriod: String
)

private data class BulkImportSummaryCounts(
    val created: Int,
    val duplicates: Int,
    val ignored: Int,
    val failed: Int
)

private data class DeviceSmsMessage(
    val id: Long,
    val body: String
)

private const val BULK_IMPORT_BATCH_SIZE = 100

private enum class HomeTab(val label: String) {
    Overview("Overview"),
    SmsImport("SMS import"),
    Settings("Settings")
}

@Composable
fun HomeScreen(
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val user by Clerk.userFlow.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFormatter = remember { DateTimeFormatter.ofPattern("yyyy-MM") }
    val currentMonth = remember { YearMonth.now().format(dateFormatter) }

    var options by remember {
        mutableStateOf(
            SettingsOptions(
                currency = listOf("USD", "EUR", "TZS", "KES"),
                dateFormat = listOf("medium"),
                firstDayOfWeek = listOf("monday"),
                theme = listOf("system")
            )
        )
    }
    var onboarding by remember { mutableStateOf(loadOnboardingPrefs(context)) }
    var loadingSummary by remember { mutableStateOf(false) }
    var summaryError by remember { mutableStateOf<String?>(null) }
    var summaryData by remember { mutableStateOf<SummaryResponse?>(null) }
    var refreshNonce by remember { mutableStateOf(0) }
    var watchedSenders by remember { mutableStateOf(loadWatchedSenders(context)) }
    var showWidgetSummary by remember { mutableStateOf(loadWidgetSummaryPreference(context)) }
    var selectedTab by remember { mutableStateOf(HomeTab.Overview) }

    LaunchedEffect(Unit) {
        scope.launch {
            fetchSettingsOptions().onSuccess { fetched ->
                options = fetched
            }
        }
        watchedSenders = loadWatchedSenders(context)
    }

    LaunchedEffect(onboarding?.budgetPeriod, refreshNonce) {
        if (onboarding == null) return@LaunchedEffect
        loadingSummary = true
        summaryError = null
        summaryData = null
        scope.launch {
            fetchSummary(month = currentMonth, trendMonths = 6)
                .onSuccess {
                    Log.d(HOME_TAG, "Summary loaded for month=${it.period.month}")
                    Log.d(
                        HOME_TAG,
                        "currentMonth income=${it.currentMonth.income}, expenses=${it.currentMonth.expenses}, balance=${it.currentMonth.balance}, transactions=${it.currentMonth.transactionsCount}"
                    )
                    Log.d(
                        HOME_TAG,
                        "allTime income=${it.allTime.income}, expenses=${it.allTime.expenses}, balance=${it.allTime.balance}, transactions=${it.allTime.transactionsCount}"
                    )
                    Log.d(HOME_TAG, "trend=${it.trend.joinToString(prefix = "[", postfix = "]")}")
                    Log.d(HOME_TAG, "expenseByCategory=${it.expenseByCategory.joinToString(prefix = "[", postfix = "]")}")
                    summaryData = it
                }
                .onFailure { summaryError = it.message ?: "Unable to load budget summary." }
            loadingSummary = false
        }
    }

    if (onboarding == null) {
        OnboardingSetupScreen(
            options = options,
            onSave = { currency, budgetPeriod ->
                val prefs = OnboardingPrefs(currency = currency, budgetPeriod = budgetPeriod)
                onboarding = prefs
                saveOnboardingPrefs(context, prefs)
            },
            modifier = modifier
        )
        return
    }

    if (loadingSummary) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (summaryError != null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Could not load summary", fontWeight = FontWeight.Bold)
            Text(summaryError.orEmpty(), textAlign = TextAlign.Center)
            OutlinedButton(onClick = { onboarding = null }) { Text("Redo setup") }
            Button(onClick = onSignOut) { Text("Sign out") }
        }
        return
    }

    val summary = summaryData ?: return
    val prefs = onboarding ?: return

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            HomeTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = { Text(tab.label) }
                )
            }
        }

        when (selectedTab) {
            HomeTab.Overview -> {
                OverviewTabContent(
                    summary = summary,
                    currency = prefs.currency,
                    watchedSenders = watchedSenders,
                    onRefresh = { refreshNonce++ }
                )
            }
            HomeTab.SmsImport -> {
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
            HomeTab.Settings -> {
                SettingsTabContent(
                    options = options,
                    prefs = prefs,
                    showWidgetSummary = showWidgetSummary,
                    onSavePreferences = { currency, budgetPeriod ->
                        val updatedPrefs = OnboardingPrefs(currency = currency, budgetPeriod = budgetPeriod)
                        onboarding = updatedPrefs
                        saveOnboardingPrefs(context, updatedPrefs)
                    },
                    onShowWidgetSummaryChanged = { enabled ->
                        showWidgetSummary = enabled
                        saveWidgetSummaryPreference(context, enabled)
                        HomeScreenWidgetProvider.updateAllWidgets(context)
                    },
                    onRedoSetup = { onboarding = null },
                    onSignOut = onSignOut
                )
            }
        }
    }
}

@Composable
private fun OverviewTabContent(
    summary: SummaryResponse,
    currency: String,
    watchedSenders: List<String>,
    onRefresh: () -> Unit
) {
    val topCategories = summary.expenseByCategory.sortedByDescending { it.amount }.take(5)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Overview", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(currency, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = onRefresh) {
                    Text("Refresh")
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(summary.period.month, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BudgetRing(
                        remaining = summary.currentMonth.balance,
                        totalIncome = summary.currentMonth.income,
                        currency = currency,
                        accent = Color(0xFF65A30D)
                    )
                }
            }
        }
        item {
            Text("Top expense categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        item {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(topCategories) { category ->
                    CategorySquareCard(
                        title = category.categoryName,
                        amount = category.amount,
                        currency = currency
                    )
                }
            }
        }
        item {
            HorizontalDivider(thickness = DividerDefaults.Thickness)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Watched senders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        item {
            if (watchedSenders.isEmpty()) {
                Text(
                    "No watched senders yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(watchedSenders) { sender ->
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF65A30D)
                        ) {
                            Text(
                                text = sender,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        item {
            HorizontalDivider(thickness = DividerDefaults.Thickness)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Manage SMS imports and account actions in the tabs above.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SmsImportTabContent(
    watchedSenders: List<String>,
    onAddSender: (String) -> Unit,
    onRemoveSender: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var showSenderPicker by remember { mutableStateOf(false) }
    var senderSearchQuery by remember { mutableStateOf("") }
    var deviceSenders by remember { mutableStateOf<List<String>>(emptyList()) }
    var hasSmsPermission by remember { mutableStateOf(isSmsPermissionGranted(context)) }
    var importingSender by remember { mutableStateOf<String?>(null) }
    var importProgressText by remember { mutableStateOf<String?>(null) }
    var importSummaryDialog by remember { mutableStateOf<String?>(null) }
    val filteredSenders = remember(deviceSenders, senderSearchQuery) {
        val query = senderSearchQuery.trim()
        if (query.isBlank()) deviceSenders
        else deviceSenders.filter { it.contains(query, ignoreCase = true) }
    }

    LaunchedEffect(hasSmsPermission) {
        deviceSenders = loadDeviceSmsSenders(context)
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermission = isSmsPermissionGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("SMS import interface", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Choose a sender from your device SMS list to watch. Matching messages can be imported for budget tracking.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = { showSenderPicker = !showSenderPicker },
            modifier = Modifier.fillMaxWidth(),
            enabled = hasSmsPermission
        ) {
            Text(if (showSenderPicker) "Hide sender list" else "Add sender")
        }
        if (showSenderPicker && hasSmsPermission) {
            OutlinedTextField(
                value = senderSearchQuery,
                onValueChange = { senderSearchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search sender") },
                singleLine = true
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (filteredSenders.isEmpty()) {
                        Text(
                            "No matching senders",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    } else {
                        filteredSenders.forEach { sender ->
                            OutlinedButton(
                                onClick = {
                                    onAddSender(sender)
                                    showSenderPicker = false
                                    senderSearchQuery = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(sender)
                            }
                        }
                    }
                }
            }
        }
        if (!hasSmsPermission) {
            Text(
                "Enable SMS permission to load sender list.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (deviceSenders.isEmpty()) {
            Text(
                "No senders found on this device.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HorizontalDivider(thickness = DividerDefaults.Thickness)
        Text("Watched senders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        if (watchedSenders.isEmpty()) {
            Text("No watched senders yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            watchedSenders.forEach { sender ->
                Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(sender)
                        val lastSyncedId = loadLastSyncedSmsId(context, sender)
                        val lastSyncedAtMillis = loadLastSyncedAtMillis(context, sender)
                        Text(
                            text = if (lastSyncedId < 0L) {
                                "Last synced: never"
                            } else {
                                "Last synced: id $lastSyncedId at ${formatSyncTimestamp(lastSyncedAtMillis)}"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = hasSmsPermission && importingSender != sender,
                                onClick = {
                                    importingSender = sender
                                    scope.launch {
                                        try {
                                            val allMessages = withContext(Dispatchers.IO) {
                                                loadDeviceSmsMessagesForSender(context, sender)
                                            }
                                            if (allMessages.isEmpty()) {
                                                importSummaryDialog =
                                                    "Sender: $sender\nMessages found: 0\nStatus: No existing messages to import."
                                                return@launch
                                            }

                                            val lastSyncedId = loadLastSyncedSmsId(context, sender)
                                            val newMessages = allMessages
                                                .filter { it.id > lastSyncedId }
                                                .sortedBy { it.id }

                                            if (newMessages.isEmpty()) {
                                                importSummaryDialog =
                                                    "Sender: $sender\n" +
                                                        "Messages found: ${allMessages.size}\n" +
                                                        "New messages: 0\n" +
                                                        "Status: Up to date."
                                                return@launch
                                            }

                                            val batches = newMessages.chunked(BULK_IMPORT_BATCH_SIZE)
                                            var total = BulkImportSummaryCounts(created = 0, duplicates = 0, ignored = 0, failed = 0)
                                            var unknownSummaryBatches = 0
                                            var syncedNewMessages = 0

                                            for ((index, batch) in batches.withIndex()) {
                                                val importedSoFar = index * BULK_IMPORT_BATCH_SIZE
                                                importProgressText =
                                                    "Importing batch ${index + 1}/${batches.size} (${importedSoFar}/${newMessages.size} new messages)..."

                                                val result = importSmsBulk(
                                                    messages = batch.map { it.body },
                                                    timestamp = System.currentTimeMillis(),
                                                    includeFeeInExpense = false
                                                )
                                                result.onSuccess {
                                                    val summary = extractBulkImportSummaryCounts(it)
                                                    if (summary != null) {
                                                        total += summary
                                                    } else {
                                                        unknownSummaryBatches += 1
                                                    }
                                                    syncedNewMessages += batch.size
                                                    val latestSyncedId = batch.lastOrNull()?.id
                                                    if (latestSyncedId != null) {
                                                        saveLastSyncedSmsId(context, sender, latestSyncedId)
                                                        saveLastSyncedAtMillis(context, sender, System.currentTimeMillis())
                                                    }
                                                }.onFailure {
                                                    importSummaryDialog =
                                                        "Sender: $sender\n" +
                                                            "Messages found: ${allMessages.size}\n" +
                                                            "New messages attempted: ${newMessages.size}\n" +
                                                            "New messages synced: $syncedNewMessages\n" +
                                                            "Completed batches: $index/${batches.size}\n" +
                                                            "Status: Failed.\n" +
                                                            "Reason: ${it.message ?: "Unknown error"}"
                                                    return@launch
                                                }
                                            }

                                            importSummaryDialog =
                                                "Sender: $sender\n" +
                                                    "Messages found: ${allMessages.size}\n" +
                                                    "New messages synced: ${newMessages.size}\n" +
                                                    "Batches: ${batches.size} (max $BULK_IMPORT_BATCH_SIZE per request)\n" +
                                                    "Created: ${total.created}\n" +
                                                    "Duplicates: ${total.duplicates}\n" +
                                                    "Ignored: ${total.ignored}\n" +
                                                    "Failed: ${total.failed}\n" +
                                                    if (unknownSummaryBatches > 0) {
                                                        "Unknown summary batches: $unknownSummaryBatches\nStatus: Completed with partial summary."
                                                    } else {
                                                        "Status: Success."
                                                    }
                                        } finally {
                                            importingSender = null
                                            importProgressText = null
                                            HomeScreenWidgetProvider.updateAllWidgets(context)
                                        }
                                    }
                                }
                            ) {
                                Text(if (importingSender == sender) "Importing..." else "Import all")
                            }
                            OutlinedButton(onClick = { onRemoveSender(sender) }) {
                                Text("Remove")
                            }
                        }
                        if (importingSender == sender && !importProgressText.isNullOrBlank()) {
                            Text(
                                text = importProgressText.orEmpty(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        if (importSummaryDialog != null) {
            AlertDialog(
                onDismissRequest = { importSummaryDialog = null },
                title = { Text("Import summary") },
                text = { Text(importSummaryDialog.orEmpty()) },
                confirmButton = {
                    TextButton(onClick = { importSummaryDialog = null }) {
                        Text("OK")
                    }
                }
            )
        }
    }
}

@Composable
private fun SettingsTabContent(
    options: SettingsOptions,
    prefs: OnboardingPrefs,
    showWidgetSummary: Boolean,
    onSavePreferences: (currency: String, budgetPeriod: String) -> Unit,
    onShowWidgetSummaryChanged: (Boolean) -> Unit,
    onRedoSetup: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currencyExpanded by remember { mutableStateOf(false) }
    var periodExpanded by remember { mutableStateOf(false) }
    var selectedCurrency by remember(prefs.currency) { mutableStateOf(prefs.currency) }
    var selectedPeriod by remember(prefs.budgetPeriod) { mutableStateOf(prefs.budgetPeriod) }
    var hasSmsPermission by remember { mutableStateOf(isSmsPermissionGranted(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPermission = granted
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermission = isSmsPermissionGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Update your preferences and account session.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp
        ) {
            ListItem(
                headlineContent = { Text("SMS permission", fontWeight = FontWeight.SemiBold) },
                supportingContent = {
                    Text(
                        if (hasSmsPermission) {
                            "Enable SMS import access. Turning off opens app settings."
                        } else {
                            "Enable SMS import access."
                        }
                    )
                },
                trailingContent = {
                    Switch(
                        checked = hasSmsPermission,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                permissionLauncher.launch(Manifest.permission.READ_SMS)
                            } else {
                                openAppPermissionSettings(context)
                            }
                        }
                    )
                }
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp
        ) {
            ListItem(
                headlineContent = { Text("Show summary in home widget", fontWeight = FontWeight.SemiBold) },
                supportingContent = {
                    Text(
                        "Turn off to keep widget details private."
                    )
                },
                trailingContent = {
                    Switch(
                        checked = showWidgetSummary,
                        onCheckedChange = onShowWidgetSummaryChanged
                    )
                }
            )
        }

        Box {
            OutlinedButton(onClick = { currencyExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Currency: $selectedCurrency")
            }
            DropdownMenu(expanded = currencyExpanded, onDismissRequest = { currencyExpanded = false }) {
                options.currency.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            selectedCurrency = item
                            currencyExpanded = false
                        }
                    )
                }
            }
        }

        Box {
            OutlinedButton(onClick = { periodExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Budget period: $selectedPeriod")
            }
            DropdownMenu(expanded = periodExpanded, onDismissRequest = { periodExpanded = false }) {
                listOf("monthly", "weekly").forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            selectedPeriod = item
                            periodExpanded = false
                        }
                    )
                }
            }
        }

        Button(
            onClick = { onSavePreferences(selectedCurrency, selectedPeriod) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save preferences")
        }

        HorizontalDivider(thickness = DividerDefaults.Thickness)
        Text("Available date formats: ${options.dateFormat.joinToString()}")
        Text("First day of week options: ${options.firstDayOfWeek.joinToString()}")
        Text("Theme options: ${options.theme.joinToString()}")

        HorizontalDivider(thickness = DividerDefaults.Thickness)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onRedoSetup) { Text("Redo setup") }
            Button(onClick = onSignOut) { Text("Sign out") }
        }
    }
}

@Composable
private fun OnboardingSetupScreen(
    options: SettingsOptions,
    onSave: (currency: String, budgetPeriod: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var currencyExpanded by remember { mutableStateOf(false) }
    var periodExpanded by remember { mutableStateOf(false) }
    var selectedCurrency by remember { mutableStateOf(options.currency.firstOrNull().orEmpty()) }
    var selectedPeriod by remember { mutableStateOf("monthly") }
    LaunchedEffect(options.currency) {
        if (selectedCurrency.isBlank() && options.currency.isNotEmpty()) {
            selectedCurrency = options.currency.first()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.Start
    ) {
        Text("Bajeti", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
        Text("First-time setup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Choose your currency and budget period to personalize your dashboard.")

        Box {
            OutlinedButton(onClick = { currencyExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Currency: $selectedCurrency")
            }
            DropdownMenu(expanded = currencyExpanded, onDismissRequest = { currencyExpanded = false }) {
                options.currency.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            selectedCurrency = item
                            currencyExpanded = false
                        }
                    )
                }
            }
        }

        Box {
            OutlinedButton(onClick = { periodExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Budget period: $selectedPeriod")
            }
            DropdownMenu(expanded = periodExpanded, onDismissRequest = { periodExpanded = false }) {
                listOf("monthly", "weekly").forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            selectedPeriod = item
                            periodExpanded = false
                        }
                    )
                }
            }
        }

        Button(
            onClick = { onSave(selectedCurrency, selectedPeriod) },
            enabled = selectedCurrency.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text("Continue")
        }
    }
}

@Composable
private fun BudgetRing(
    remaining: Double,
    totalIncome: Double,
    currency: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val progress = if (totalIncome <= 0.0) 0f else (remaining / totalIncome).toFloat().coerceIn(0f, 1f)
    Box(
        modifier = modifier.size(190.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 18.dp.toPx()
            val diameter = size.minDimension
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)
            drawArc(
                color = Color(0xFFE8E8E8),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Remaining", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${currency} ${"%,.0f".format(remaining)}",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun CategorySquareCard(
    title: String,
    amount: Double,
    currency: String
) {
    Surface(
        modifier = Modifier.size(124.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color(0xFFD11F41)),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "$currency ${"%,.0f".format(amount)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private suspend fun importSmsBulk(
    messages: List<String>,
    timestamp: Long,
    includeFeeInExpense: Boolean
): Result<JSONObject> = withContext(Dispatchers.IO) {
    if (messages.isEmpty()) {
        return@withContext Result.failure(IllegalArgumentException("No messages provided"))
    }
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/sms/bulk").openConnection() as HttpURLConnection)
        connection.requestMethod = "POST"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")
        connection.doOutput = true

        val payload = JSONObject().apply {
            put("messages", JSONArray(messages))
            put("timestamp", timestamp)
            put("includeFeeInExpense", includeFeeInExpense)
        }

        connection.outputStream.use { output ->
            output.write(payload.toString().toByteArray(Charsets.UTF_8))
        }

        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        Log.d(HOME_TAG, "POST /api/sms/bulk responseCode=$responseCode body=$rawBody")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        if (rawBody.isBlank()) JSONObject() else runCatching { JSONObject(rawBody) }.getOrDefault(JSONObject())
    }
}

private suspend fun fetchSummary(month: String, trendMonths: Int): Result<SummaryResponse> = withContext(Dispatchers.IO) {
    if (!isValidMonth(month)) return@withContext Result.failure(IllegalArgumentException("Invalid month format (YYYY-MM)."))
    val trend = trendMonths.coerceIn(1, 24)
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/summary?month=$month&trendMonths=$trend").openConnection() as HttpURLConnection)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        parseSummaryResponse(JSONObject(rawBody))
    }
}

private suspend fun fetchSettingsOptions(): Result<SettingsOptions> = withContext(Dispatchers.IO) {
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/settings/options").openConnection() as HttpURLConnection)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        parseSettingsOptions(JSONObject(rawBody))
    }
}

private suspend fun getJwtToken(): String? {
    var token: String? = null
    Clerk.session?.fetchToken()
        ?.onSuccess { token = it.jwt }
        ?.onFailure { _ -> token = null }
    return token
}

private fun parseSummaryResponse(json: JSONObject): SummaryResponse {
    val periodObj = json.getJSONObject("period")
    val currentObj = json.getJSONObject("currentMonth")
    val allTimeObj = json.getJSONObject("allTime")
    val trendArray = json.optJSONArray("trend") ?: JSONArray()
    val categoriesArray = json.optJSONArray("expenseByCategory") ?: JSONArray()
    val trendItems = buildList {
        for (i in 0 until trendArray.length()) {
            val item = trendArray.getJSONObject(i)
            add(
                SummaryTrendItem(
                    month = item.optString("month"),
                    income = item.optDouble("income", 0.0),
                    expenses = item.optDouble("expenses", 0.0),
                    balance = item.optDouble("balance", 0.0)
                )
            )
        }
    }
    val categories = buildList {
        for (i in 0 until categoriesArray.length()) {
            val item = categoriesArray.getJSONObject(i)
            add(
                ExpenseByCategory(
                    categoryId = item.optString("categoryId"),
                    categoryName = item.optString("categoryName"),
                    amount = item.optDouble("amount", 0.0)
                )
            )
        }
    }
    return SummaryResponse(
        period = SummaryPeriod(
            month = periodObj.optString("month"),
            startDate = periodObj.optString("startDate"),
            endDateExclusive = periodObj.optString("endDateExclusive")
        ),
        currentMonth = SummaryBlock(
            income = currentObj.optDouble("income", 0.0),
            expenses = currentObj.optDouble("expenses", 0.0),
            balance = currentObj.optDouble("balance", 0.0),
            transactionsCount = currentObj.optInt("transactionsCount", 0)
        ),
        allTime = SummaryBlock(
            income = allTimeObj.optDouble("income", 0.0),
            expenses = allTimeObj.optDouble("expenses", 0.0),
            balance = allTimeObj.optDouble("balance", 0.0),
            transactionsCount = allTimeObj.optInt("transactionsCount", 0)
        ),
        trend = trendItems,
        expenseByCategory = categories
    )
}

private fun parseSettingsOptions(json: JSONObject): SettingsOptions {
    return SettingsOptions(
        currency = json.optJSONArray("currency").toStringList().ifEmpty { listOf("USD") },
        dateFormat = json.optJSONArray("dateFormat").toStringList().ifEmpty { listOf("medium") },
        firstDayOfWeek = json.optJSONArray("firstDayOfWeek").toStringList().ifEmpty { listOf("monday") },
        theme = json.optJSONArray("theme").toStringList().ifEmpty { listOf("system") }
    )
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) {
            add(optString(i))
        }
    }
}

private fun isValidMonth(value: String): Boolean {
    return try {
        YearMonth.parse(value, DateTimeFormatter.ofPattern("yyyy-MM"))
        true
    } catch (_: DateTimeParseException) {
        false
    }
}

private fun Double.formatMoney(currency: String): String {
    return "$currency ${"%,.2f".format(this)}"
}

private fun extractBulkImportSummaryCounts(response: Any?): BulkImportSummaryCounts? {
    val summary = response.readObjectProperty("summary") ?: return null
    return BulkImportSummaryCounts(
        created = summary.readIntProperty("created"),
        duplicates = summary.readIntProperty("duplicates"),
        ignored = summary.readIntProperty("ignored"),
        failed = summary.readIntProperty("failed")
    )
}

private operator fun BulkImportSummaryCounts.plus(other: BulkImportSummaryCounts): BulkImportSummaryCounts {
    return BulkImportSummaryCounts(
        created = created + other.created,
        duplicates = duplicates + other.duplicates,
        ignored = ignored + other.ignored,
        failed = failed + other.failed
    )
}

private fun Any?.readObjectProperty(name: String): Any? {
    if (this == null) return null
    if (this is JSONObject) return opt(name)
    if (this is Map<*, *>) return this[name]
    val getterName = "get${name.replaceFirstChar { it.uppercase() }}"
    val getterValue = runCatching {
        javaClass.methods.firstOrNull { it.name == getterName && it.parameterCount == 0 }?.invoke(this)
    }.getOrNull()
    if (getterValue != null) return getterValue
    return runCatching {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)
    }.getOrNull()
}

private fun Any?.readIntProperty(name: String): Int {
    val value = this.readObjectProperty(name)
    return when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: 0
        else -> 0
    }
}

private fun pickCategoryColor(categoryName: String): Color {
    val key = categoryName.lowercase()
    return when {
        key.contains("food") || key.contains("housing") -> Color(0xFFEAB308)
        key.contains("health") -> Color(0xFFE11D48)
        key.contains("grocer") -> Color(0xFF3B82F6)
        key.contains("entertain") -> Color(0xFF737373)
        else -> Color(0xFF06B6D4)
    }
}

private fun loadOnboardingPrefs(context: android.content.Context): OnboardingPrefs? {
    val prefs = context.getSharedPreferences("bajeti_onboarding", android.content.Context.MODE_PRIVATE)
    val currency = prefs.getString("currency", null)
    val period = prefs.getString("budget_period", null)
    return if (currency.isNullOrBlank() || period.isNullOrBlank()) null else OnboardingPrefs(currency, period)
}

private fun saveOnboardingPrefs(context: android.content.Context, data: OnboardingPrefs) {
    context.getSharedPreferences("bajeti_onboarding", android.content.Context.MODE_PRIVATE)
        .edit()
        .putString("currency", data.currency)
        .putString("budget_period", data.budgetPeriod)
        .apply()
}

private fun loadWidgetSummaryPreference(context: android.content.Context): Boolean {
    return context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .getBoolean("show_summary", true)
}

private fun saveWidgetSummaryPreference(context: android.content.Context, showSummary: Boolean) {
    context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putBoolean("show_summary", showSummary)
        .apply()
}

private fun loadWatchedSenders(context: android.content.Context): List<String> {
    val prefs = context.getSharedPreferences("sms_watch_prefs", android.content.Context.MODE_PRIVATE)
    return prefs.getStringSet("watched_senders", emptySet())
        .orEmpty()
        .filter { it.isNotBlank() }
        .sorted()
}

private fun saveWatchedSenders(context: android.content.Context, senders: List<String>) {
    context.getSharedPreferences("sms_watch_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putStringSet("watched_senders", senders.toSet())
        .apply()
}

private fun loadLastSyncedSmsId(context: android.content.Context, sender: String): Long {
    val prefs = context.getSharedPreferences("sms_sync_prefs", android.content.Context.MODE_PRIVATE)
    return prefs.getLong(senderSyncKey(sender), -1L)
}

private fun loadLastSyncedAtMillis(context: android.content.Context, sender: String): Long {
    val prefs = context.getSharedPreferences("sms_sync_prefs", android.content.Context.MODE_PRIVATE)
    return prefs.getLong(senderSyncTimeKey(sender), -1L)
}

private fun saveLastSyncedSmsId(context: android.content.Context, sender: String, smsId: Long) {
    context.getSharedPreferences("sms_sync_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putLong(senderSyncKey(sender), smsId)
        .apply()
}

private fun saveLastSyncedAtMillis(context: android.content.Context, sender: String, timestampMillis: Long) {
    context.getSharedPreferences("sms_sync_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putLong(senderSyncTimeKey(sender), timestampMillis)
        .apply()
}

private fun senderSyncKey(sender: String): String {
    return "last_synced_sms_id_${sender.trim().lowercase()}"
}

private fun senderSyncTimeKey(sender: String): String {
    return "last_synced_sms_at_${sender.trim().lowercase()}"
}

private fun formatSyncTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return "unknown time"
    return runCatching {
        val dateTime = Instant.ofEpochMilli(timestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()
        dateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrElse { "unknown time" }
}

private fun loadDeviceSmsSenders(context: android.content.Context): List<String> {
    val hasSmsPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED
    if (!hasSmsPermission) return emptyList()

    val senderSet = linkedSetOf<String>()
    val projection = arrayOf(Telephony.Sms.ADDRESS)
    val sortOrder = "${Telephony.Sms.DATE} DESC"

    runCatching {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            if (addressIndex < 0) return@use
            while (cursor.moveToNext()) {
                val sender = cursor.getString(addressIndex)?.trim().orEmpty()
                if (sender.isNotBlank()) {
                    senderSet.add(sender)
                }
            }
        }
    }.onFailure {
        Log.w(HOME_TAG, "Unable to load SMS senders", it)
    }

    return senderSet.toList()
}

private fun isSmsPermissionGranted(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun openAppPermissionSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    context.startActivity(intent)
}

private fun loadDeviceSmsMessagesForSender(context: android.content.Context, sender: String): List<DeviceSmsMessage> {
    val hasSmsPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED
    if (!hasSmsPermission) return emptyList()

    val messages = mutableListOf<DeviceSmsMessage>()
    val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY)
    val selection = "${Telephony.Sms.ADDRESS} = ?"
    val selectionArgs = arrayOf(sender)
    val sortOrder = "${Telephony.Sms.DATE} DESC"

    runCatching {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndex(Telephony.Sms._ID)
            val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
            if (idIndex < 0 || bodyIndex < 0) return@use
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val body = cursor.getString(bodyIndex)?.trim().orEmpty()
                if (body.isNotBlank()) {
                    messages.add(DeviceSmsMessage(id = id, body = body))
                }
            }
        }
    }.onFailure {
        Log.w(HOME_TAG, "Unable to load SMS bodies for sender=$sender", it)
    }

    return messages
}

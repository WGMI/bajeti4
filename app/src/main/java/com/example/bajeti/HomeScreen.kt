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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.random.Random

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
    val body: String,
    val timestampMillis: Long
)

private data class SmsCategory(
    val id: String,
    val name: String,
    val type: String,
    val isDefault: Boolean
)

private data class SmsPreviewPayload(
    val amount: String,
    val categoryId: String,
    val date: String,
    val notes: String,
    val type: String,
    val smsCounterparty: String,
    val smsCounterpartyKey: String
)

private data class SmsPreviewResponse(
    val status: String,
    val reason: String?,
    val preview: SmsPreviewPayload?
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
    var showWidgetIncomeExpense by remember { mutableStateOf(loadWidgetIncomeExpensePreference(context)) }
    var showWidgetSmsButton by remember { mutableStateOf(loadWidgetSmsBtnPreference(context)) }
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
                    showWidgetIncomeExpense = showWidgetIncomeExpense,
                    showWidgetSmsButton = showWidgetSmsButton,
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
                    onShowWidgetIncomeExpenseChanged = { enabled ->
                        showWidgetIncomeExpense = enabled
                        saveWidgetIncomeExpensePreference(context, enabled)
                        HomeScreenWidgetProvider.updateAllWidgets(context)
                    },
                    onShowWidgetSmsBtnChanged = { enabled ->
                        showWidgetSmsButton = enabled
                        saveWidgetSmsBtnPreference(context, enabled)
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
    var importStartDates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var importSettingsDialogSender by remember { mutableStateOf<String?>(null) }
    var showStartDatePickerForSender by remember { mutableStateOf<String?>(null) }
    var selectedSenderForPreview by remember { mutableStateOf<String?>(null) }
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

    if (selectedSenderForPreview != null) {
        SenderPreviewScreen(
            sender = selectedSenderForPreview.orEmpty(),
            hasSmsPermission = hasSmsPermission,
            onBack = { selectedSenderForPreview = null }
        )
        return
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
                        val importStartDate = importStartDates[sender].orEmpty()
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
                                            val normalizedStartDate = importStartDate.trim()
                                            val startAtMillis = if (normalizedStartDate.isBlank()) {
                                                null
                                            } else {
                                                parseStartDateToMillis(normalizedStartDate)
                                            }
                                            if (normalizedStartDate.isNotBlank() && startAtMillis == null) {
                                                importSummaryDialog =
                                                    "Sender: $sender\n" +
                                                        "Status: Invalid start date.\n" +
                                                        "Use YYYY-MM-DD (example: 2026-04-01)."
                                                return@launch
                                            }
                                            val allMessages = withContext(Dispatchers.IO) {
                                                loadDeviceSmsMessagesForSender(context, sender)
                                            }
                                            if (allMessages.isEmpty()) {
                                                importSummaryDialog =
                                                    "Sender: $sender\nMessages found: 0\nStatus: No existing messages to import."
                                                return@launch
                                            }

                                            val lastSyncedId = loadLastSyncedSmsId(context, sender)
                                            val messagesByDate = if (startAtMillis == null) {
                                                allMessages
                                            } else {
                                                allMessages.filter { it.timestampMillis >= startAtMillis }
                                            }
                                            val newMessages = messagesByDate
                                                .filter { startAtMillis != null || it.id > lastSyncedId }
                                                .sortedBy { it.id }

                                            if (newMessages.isEmpty()) {
                                                importSummaryDialog =
                                                    "Sender: $sender\n" +
                                                        "Messages found: ${allMessages.size}\n" +
                                                        if (startAtMillis != null) "Messages from start date: ${messagesByDate.size}\n" else "" +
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
                                                    if (startAtMillis != null) "Messages from start date: ${messagesByDate.size}\n" else "" +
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
                            IconButton(
                                enabled = importingSender != sender,
                                onClick = { importSettingsDialogSender = sender }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Import settings"
                                )
                            }
                            IconButton(
                                enabled = importingSender != sender,
                                onClick = { selectedSenderForPreview = sender }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Visibility,
                                    contentDescription = "Preview sender messages"
                                )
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
        if (importSettingsDialogSender != null) {
            val sender = importSettingsDialogSender.orEmpty()
            val currentStartDate = importStartDates[sender].orEmpty()
            AlertDialog(
                onDismissRequest = { importSettingsDialogSender = null },
                title = { Text("Import settings") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Sender: $sender")
                        Text(
                            text = if (currentStartDate.isBlank()) {
                                "Start date: not set"
                            } else {
                                "Start date: $currentStartDate"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showStartDatePickerForSender = sender }) {
                                Text("Select date")
                            }
                            OutlinedButton(
                                onClick = {
                                    importStartDates = importStartDates.toMutableMap().apply {
                                        remove(sender)
                                    }
                                }
                            ) {
                                Text("Clear date")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                clearLastSyncedState(context, sender)
                                importSettingsDialogSender = null
                                importSummaryDialog =
                                    "Sender: $sender\nStatus: Import state reset. You can reimport now."
                            }
                        ) {
                            Text("Reset import state")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { importSettingsDialogSender = null }) {
                        Text("Done")
                    }
                }
            )
        }
        if (showStartDatePickerForSender != null) {
            val sender = showStartDatePickerForSender.orEmpty()
            val datePickerState = rememberDatePickerState()
            DatePickerDialog(
                onDismissRequest = { showStartDatePickerForSender = null },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val selectedMillis = datePickerState.selectedDateMillis
                            if (selectedMillis != null) {
                                val selectedDate = formatDatePickerSelection(selectedMillis)
                                if (selectedDate != null) {
                                    importStartDates = importStartDates.toMutableMap().apply {
                                        put(sender, selectedDate)
                                    }
                                }
                            }
                            showStartDatePickerForSender = null
                        }
                    ) {
                        Text("OK")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showStartDatePickerForSender = null }) {
                        Text("Cancel")
                    }
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }
    }
}

@Composable
private fun SenderPreviewScreen(
    sender: String,
    hasSmsPermission: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshNonce by remember { mutableStateOf(0) }
    var loadingMessages by remember { mutableStateOf(true) }
    var screenError by remember { mutableStateOf<String?>(null) }
    var messages by remember(sender) { mutableStateOf<List<DeviceSmsMessage>>(emptyList()) }
    var previewingMessageId by remember { mutableStateOf<Long?>(null) }
    var editorMessage by remember { mutableStateOf<DeviceSmsMessage?>(null) }
    var editorDraft by remember { mutableStateOf<SmsPreviewPayload?>(null) }
    var editorCategories by remember { mutableStateOf<List<SmsCategory>>(emptyList()) }
    var editorStatus by remember { mutableStateOf("") }
    var editorNeedsCategory by remember { mutableStateOf(false) }
    var savingTransaction by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf<String?>(null) }

    fun closeEditor() {
        editorMessage = null
        editorDraft = null
        editorCategories = emptyList()
        editorStatus = ""
        editorNeedsCategory = false
    }

    LaunchedEffect(sender, hasSmsPermission, refreshNonce) {
        loadingMessages = true
        screenError = null
        if (!hasSmsPermission) {
            messages = emptyList()
            loadingMessages = false
            return@LaunchedEffect
        }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val syncedId = loadLastSyncedSmsId(context, sender)
                loadDeviceSmsMessagesForSender(context, sender)
                    .filter { it.id > syncedId }
                    .sortedByDescending { it.timestampMillis }
            }
        }
        result.onSuccess {
            messages = it
        }.onFailure {
            messages = emptyList()
            screenError = it.message ?: "Failed to load sender messages."
        }
        loadingMessages = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to sender list"
                    )
                }
                Text(
                    "Preview sender",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = { refreshNonce++ },
                enabled = !loadingMessages
            ) {
                Text("Refresh")
            }
        }
        Text(sender, color = MaterialTheme.colorScheme.onSurfaceVariant)

        when {
            !hasSmsPermission -> {
                Text(
                    "Enable SMS permission to view sender messages.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            loadingMessages -> {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            screenError != null -> {
                Text(screenError.orEmpty(), color = MaterialTheme.colorScheme.error)
            }
            messages.isEmpty() -> {
                Text(
                    "No new messages found for this sender.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> {
                Text(
                    "New SMS messages ready for preview: ${messages.size}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages) { message ->
                        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    formatSyncTimestamp(message.timestampMillis),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(message.body, style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(
                                    enabled = previewingMessageId != message.id && !savingTransaction,
                                    onClick = {
                                        previewingMessageId = message.id
                                        scope.launch {
                                            previewSmsMessage(
                                                message = message.body,
                                                timestamp = message.timestampMillis,
                                                includeFeeInExpense = false
                                            ).onSuccess { response ->
                                                Log.d(
                                                    HOME_TAG,
                                                    "Preview clicked sender=$sender smsId=${message.id} status=${response.status} reason=${response.reason ?: "none"} preview=${response.preview}"
                                                )
                                                when (response.status) {
                                                    "ignored" -> {
                                                        infoDialog = response.reason
                                                            ?: "This SMS could not be parsed into a transaction."
                                                    }
                                                    "ready", "needs_category" -> {
                                                        val preview = response.preview
                                                        if (preview == null) {
                                                            infoDialog = "No preview returned for this SMS."
                                                        } else {
                                                            fetchSmsCategories()
                                                                .onSuccess { categories ->
                                                                    editorMessage = message
                                                                    editorDraft = preview
                                                                    editorCategories = categories
                                                                    editorStatus = response.status
                                                                    editorNeedsCategory = response.status == "needs_category"
                                                                }
                                                                .onFailure {
                                                                    infoDialog = it.message
                                                                        ?: "Failed to load categories."
                                                                }
                                                        }
                                                    }
                                                    else -> {
                                                        infoDialog =
                                                            "Unexpected status from preview endpoint: ${response.status}"
                                                    }
                                                }
                                            }.onFailure {
                                                Log.e(
                                                    HOME_TAG,
                                                    "Preview failed sender=$sender smsId=${message.id}",
                                                    it
                                                )
                                                infoDialog = it.message ?: "Unable to preview this SMS."
                                            }
                                            previewingMessageId = null
                                        }
                                    }
                                ) {
                                    Text(
                                        if (previewingMessageId == message.id) {
                                            "Previewing..."
                                        } else {
                                            "Preview SMS"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editorMessage != null && editorDraft != null) {
        val activeMessage = editorMessage
        val activeDraft = editorDraft
        if (activeMessage != null && activeDraft != null) {
            SmsPreviewEditorDialog(
                sender = sender,
                status = editorStatus,
                categories = editorCategories,
                needsCategory = editorNeedsCategory,
                initialDraft = activeDraft,
                saving = savingTransaction,
                onDismiss = { if (!savingTransaction) closeEditor() },
                onSave = { updatedDraft ->
                    savingTransaction = true
                    scope.launch {
                        createTransactionFromSms(updatedDraft)
                            .onSuccess {
                                val currentSyncedId = loadLastSyncedSmsId(context, sender)
                                if (activeMessage.id > currentSyncedId) {
                                    saveLastSyncedSmsId(context, sender, activeMessage.id)
                                    saveLastSyncedAtMillis(context, sender, System.currentTimeMillis())
                                }
                                messages = messages.filterNot { it.id == activeMessage.id }
                                infoDialog = "Transaction saved."
                                closeEditor()
                                HomeScreenWidgetProvider.updateAllWidgets(context)
                            }
                            .onFailure {
                                infoDialog = it.message ?: "Failed to save transaction."
                            }
                        savingTransaction = false
                    }
                }
            )
        }
    }

    if (infoDialog != null) {
        AlertDialog(
            onDismissRequest = { infoDialog = null },
            title = { Text("Sender preview") },
            text = { Text(infoDialog.orEmpty()) },
            confirmButton = {
                TextButton(onClick = { infoDialog = null }) {
                    Text("OK")
                }
            }
        )
    }
}

@Composable
private fun SmsPreviewEditorDialog(
    sender: String,
    status: String,
    categories: List<SmsCategory>,
    needsCategory: Boolean,
    initialDraft: SmsPreviewPayload,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (SmsPreviewPayload) -> Unit
) {
    var amount by remember(initialDraft) { mutableStateOf(initialDraft.amount) }
    var categoryId by remember(initialDraft) { mutableStateOf(initialDraft.categoryId) }
    var date by remember(initialDraft) { mutableStateOf(initialDraft.date) }
    var notes by remember(initialDraft) { mutableStateOf(initialDraft.notes) }
    var type by remember(initialDraft) { mutableStateOf(initialDraft.type) }
    var smsCounterparty by remember(initialDraft) { mutableStateOf(initialDraft.smsCounterparty) }
    var smsCounterpartyKey by remember(initialDraft) { mutableStateOf(initialDraft.smsCounterpartyKey) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var typeExpanded by remember { mutableStateOf(false) }

    val selectedCategoryName = categories.firstOrNull { it.id == categoryId }?.name ?: "Choose category"
    val amountValue = amount.trim().toDoubleOrNull()
    val normalizedType = type.trim().lowercase()
    val canSave = !saving &&
        amountValue != null &&
        amountValue > 0 &&
        date.trim().isNotBlank() &&
        categoryId.trim().isNotBlank() &&
        (normalizedType == "income" || normalizedType == "expense")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SMS preview editor") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text("Sender: $sender")
                Text("Preview status: $status", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (needsCategory) {
                    Text(
                        "Category is required for this SMS before saving.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Amount") },
                    singleLine = true
                )
                Box {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { categoryExpanded = true }
                    ) {
                        Text("Category: $selectedCategoryName")
                    }
                    DropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        categories.forEach { category ->
                            DropdownMenuItem(
                                text = { Text("${category.name} (${category.type})") },
                                onClick = {
                                    categoryId = category.id
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true
                )
                Box {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { typeExpanded = true }
                    ) {
                        Text("Type: $normalizedType")
                    }
                    DropdownMenu(
                        expanded = typeExpanded,
                        onDismissRequest = { typeExpanded = false }
                    ) {
                        listOf("income", "expense").forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item) },
                                onClick = {
                                    type = item
                                    typeExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Notes") }
                )
                OutlinedTextField(
                    value = smsCounterparty,
                    onValueChange = { smsCounterparty = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("smsCounterparty (optional)") }
                )
                OutlinedTextField(
                    value = smsCounterpartyKey,
                    onValueChange = { smsCounterpartyKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("smsCounterpartyKey (optional)") }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        SmsPreviewPayload(
                            amount = amount.trim(),
                            categoryId = categoryId.trim(),
                            date = date.trim(),
                            notes = notes.trim(),
                            type = normalizedType,
                            smsCounterparty = smsCounterparty.trim(),
                            smsCounterpartyKey = smsCounterpartyKey.trim()
                        )
                    )
                }
            ) {
                Text(if (saving) "Saving..." else "Save transaction")
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SettingsTabContent(
    options: SettingsOptions,
    prefs: OnboardingPrefs,
    showWidgetSummary: Boolean,
    showWidgetIncomeExpense: Boolean,
    showWidgetSmsButton: Boolean,
    onSavePreferences: (currency: String, budgetPeriod: String) -> Unit,
    onShowWidgetSummaryChanged: (Boolean) -> Unit,
    onShowWidgetIncomeExpenseChanged: (Boolean) -> Unit,
    onShowWidgetSmsBtnChanged: (Boolean) -> Unit,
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
        Text("Widget", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp
        ) {
            Column {
                ListItem(
                    headlineContent = { Text("Show current balance", fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("Display your current balance on the widget.") },
                    trailingContent = {
                        Switch(checked = showWidgetSummary, onCheckedChange = onShowWidgetSummaryChanged)
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ListItem(
                    headlineContent = { Text("Show income/expense breakdown", fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("Display income and expense totals on the widget.") },
                    trailingContent = {
                        Switch(checked = showWidgetIncomeExpense, onCheckedChange = onShowWidgetIncomeExpenseChanged)
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ListItem(
                    headlineContent = { Text("Show SMS import button", fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("Show the quick import button on the widget.") },
                    trailingContent = {
                        Switch(checked = showWidgetSmsButton, onCheckedChange = onShowWidgetSmsBtnChanged)
                    }
                )
            }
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

private suspend fun previewSmsMessage(
    message: String,
    timestamp: Long?,
    includeFeeInExpense: Boolean
): Result<SmsPreviewResponse> = withContext(Dispatchers.IO) {
    if (message.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("SMS message is required."))
    }
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/sms/preview").openConnection() as HttpURLConnection)
        connection.requestMethod = "POST"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")
        connection.doOutput = true

        val payload = JSONObject().apply {
            put("message", message)
            if (timestamp != null) put("timestamp", timestamp)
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
        Log.d(HOME_TAG, "POST /api/sms/preview responseCode=$responseCode body=$rawBody")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        if (rawBody.isBlank()) throw IllegalStateException("Empty preview response.")
        val json = JSONObject(rawBody)
        val status = json.optString("status").trim()
        if (status.isBlank()) throw IllegalStateException("Preview response missing status.")
        SmsPreviewResponse(
            status = status,
            reason = json.optString("reason").takeIf { it.isNotBlank() },
            preview = json.optJSONObject("preview")?.let { parseSmsPreviewPayload(it) }
        )
    }
}

private suspend fun fetchSmsCategories(): Result<List<SmsCategory>> = withContext(Dispatchers.IO) {
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/sms/categories").openConnection() as HttpURLConnection)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        Log.d(HOME_TAG, "GET /api/sms/categories responseCode=$responseCode body=$rawBody")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        parseSmsCategories(rawBody)
    }
}

private suspend fun createTransactionFromSms(preview: SmsPreviewPayload): Result<Unit> = withContext(Dispatchers.IO) {
    val amountValue = preview.amount.toDoubleOrNull()
        ?: return@withContext Result.failure(IllegalArgumentException("Amount must be a number."))
    if (amountValue <= 0.0) {
        return@withContext Result.failure(IllegalArgumentException("Amount must be greater than zero."))
    }
    val normalizedType = preview.type.trim().lowercase()
    if (normalizedType != "income" && normalizedType != "expense") {
        return@withContext Result.failure(IllegalArgumentException("Type must be income or expense."))
    }
    if (preview.categoryId.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Category is required."))
    }
    if (preview.date.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("Date is required."))
    }
    val token = getJwtToken() ?: return@withContext Result.failure(IllegalStateException("Unauthorized"))
    runCatching {
        val connection = (URL("$BASE_URL/api/transactions").openConnection() as HttpURLConnection)
        connection.requestMethod = "POST"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")
        connection.doOutput = true

        val payload = JSONObject().apply {
            put("amount", amountValue)
            put("categoryId", preview.categoryId)
            put("date", preview.date)
            put("notes", preview.notes)
            put("type", normalizedType)
            put("idempotencyKey", "sms-${System.currentTimeMillis()}-${Random.nextInt(100000, 999999)}")
        }
        connection.outputStream.use { output ->
            output.write(payload.toString().toByteArray(Charsets.UTF_8))
        }

        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        Log.d(HOME_TAG, "POST /api/transactions responseCode=$responseCode body=$rawBody")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode: $rawBody")
        Unit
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

private fun parseSmsCategories(rawBody: String): List<SmsCategory> {
    if (rawBody.isBlank()) return emptyList()
    val categoriesArray = runCatching {
        JSONArray(rawBody)
    }.getOrElse {
        JSONObject(rawBody).optJSONArray("categories") ?: JSONArray()
    }
    return buildList {
        for (i in 0 until categoriesArray.length()) {
            val item = categoriesArray.optJSONObject(i) ?: continue
            add(
                SmsCategory(
                    id = item.optString("id"),
                    name = item.optString("name"),
                    type = item.optString("type"),
                    isDefault = item.optBoolean("isDefault", false)
                )
            )
        }
    }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
}

private fun parseSmsPreviewPayload(json: JSONObject): SmsPreviewPayload {
    val amountValue = when (val rawAmount = json.opt("amount")) {
        is Number -> rawAmount.toString()
        is String -> rawAmount
        else -> ""
    }
    val normalizedType = json.optString("type").trim().lowercase().let { type ->
        if (type == "income" || type == "expense") type else "expense"
    }
    val dateValue = json.optString("date").ifBlank {
        LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
    return SmsPreviewPayload(
        amount = amountValue.trim(),
        categoryId = json.optString("categoryId").trim(),
        date = dateValue,
        notes = json.optString("notes").trim(),
        type = normalizedType,
        smsCounterparty = json.optString("smsCounterparty").trim(),
        smsCounterpartyKey = json.optString("smsCounterpartyKey").trim()
    )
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

private fun loadWidgetIncomeExpensePreference(context: android.content.Context): Boolean =
    context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .getBoolean("show_income_expense", true)

private fun saveWidgetIncomeExpensePreference(context: android.content.Context, show: Boolean) {
    context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putBoolean("show_income_expense", show)
        .apply()
}

private fun loadWidgetSmsBtnPreference(context: android.content.Context): Boolean =
    context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .getBoolean("show_sms_button", true)

private fun saveWidgetSmsBtnPreference(context: android.content.Context, show: Boolean) {
    context.getSharedPreferences("home_widget_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .putBoolean("show_sms_button", show)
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
    val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE)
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
            val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
            if (idIndex < 0 || bodyIndex < 0 || dateIndex < 0) return@use
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val body = cursor.getString(bodyIndex)?.trim().orEmpty()
                val timestampMillis = cursor.getLong(dateIndex)
                if (body.isNotBlank()) {
                    messages.add(DeviceSmsMessage(id = id, body = body, timestampMillis = timestampMillis))
                }
            }
        }
    }.onFailure {
        Log.w(HOME_TAG, "Unable to load SMS bodies for sender=$sender", it)
    }

    return messages
}

private fun clearLastSyncedState(context: android.content.Context, sender: String) {
    context.getSharedPreferences("sms_sync_prefs", android.content.Context.MODE_PRIVATE)
        .edit()
        .remove(senderSyncKey(sender))
        .remove(senderSyncTimeKey(sender))
        .apply()
}

private fun parseStartDateToMillis(date: String): Long? {
    return runCatching {
        LocalDate.parse(date.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
}

private fun formatDatePickerSelection(selectedMillis: Long): String? {
    return runCatching {
        Instant.ofEpochMilli(selectedMillis)
            .atZone(java.time.ZoneOffset.UTC)
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
    }.getOrNull()
}

package com.example.bajeti

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.clerk.api.Clerk
import com.clerk.api.network.serialization.onFailure
import com.clerk.api.network.serialization.onSuccess
import com.clerk.api.session.fetchToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private const val WIDGET_ACTION_REFRESH = "com.example.bajeti.widget.REFRESH"
private const val WIDGET_ACTION_ADD_ALL = "com.example.bajeti.widget.ADD_ALL"
private const val HOME_WIDGET_PREFS = "home_widget_prefs"
private const val PREF_SHOW_BALANCE = "show_summary"       // reuses existing key
private const val PREF_SHOW_INCOME_EXPENSE = "show_income_expense"
private const val PREF_SHOW_SMS_BUTTON = "show_sms_button"
private const val WIDGET_BASE_URL = "https://bajeti-v2.vercel.app"
private const val WIDGET_BATCH_SIZE = 100
private const val TAG = "BajetiWidget"

private data class WidgetSummaryData(val balance: String, val incomeExpense: String)
private data class WidgetSmsMessage(val id: Long, val body: String)

class HomeScreenWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        Log.i(TAG, "onUpdate: widgetIds=${appWidgetIds.toList()}")
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        Log.i(TAG, "onReceive action=$action")
        when (action) {
            WIDGET_ACTION_REFRESH -> {
                Log.i(TAG, "refresh: triggering updateAllWidgets")
                updateAllWidgets(context)
            }
            WIDGET_ACTION_ADD_ALL -> {
                Log.i(TAG, "add_all: starting async import")
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val result = importAllNewMessagesFromWatchedSenders(context)
                        Log.i(TAG, "add_all: finished — $result")
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context.applicationContext, result, Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "add_all: exception during import", e)
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(
                                context.applicationContext,
                                "Import error: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } finally {
                        updateAllWidgets(context)
                        pendingResult.finish()
                        Log.i(TAG, "add_all: widget refreshed, goAsync finished")
                    }
                }
            }
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, HomeScreenWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            Log.i(TAG, "updateAllWidgets: found ${ids.size} widget(s)")
            if (ids.isNotEmpty()) {
                updateWidgets(context, manager, ids)
            }
        }
    }
}

private fun updateWidgets(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray
) {
    val showBalance = loadShowBalanceInWidget(context)
    val showIncomeExpense = loadShowIncomeExpenseInWidget(context)
    val showSmsButton = loadShowSmsBtnInWidget(context)
    val watchedSenders = loadWatchedSendersForWidget(context)
    val newMessagesCount = countNewMessages(context, watchedSenders)
    val smsPerm = hasSmsPermission(context)

    Log.i(
        TAG,
        "updateWidgets: start — senders=${watchedSenders.size} newMessages=$newMessagesCount " +
            "smsPerm=$smsPerm showBalance=$showBalance showIncomeExpense=$showIncomeExpense showSmsBtn=$showSmsButton"
    )

    // Push a loading state immediately so the widget isn't blank while the network call runs
    appWidgetIds.forEach { widgetId ->
        val loadingViews = buildRemoteViews(
            context = context,
            newMessagesCount = newMessagesCount,
            balanceText = if (showBalance) "Loading…" else null,
            incomeExpenseText = if (showIncomeExpense) "Loading…" else null,
            showSmsButton = showSmsButton,
            isLoading = true
        )
        appWidgetManager.updateAppWidget(widgetId, loadingViews)
    }
    Log.i(TAG, "updateWidgets: loading state pushed to ${appWidgetIds.size} widget(s)")

    CoroutineScope(Dispatchers.IO).launch {
        Log.i(TAG, "updateWidgets: fetching JWT token…")
        val summary: WidgetSummaryData? = if (showBalance || showIncomeExpense) {
            Log.i(TAG, "updateWidgets: summary needed — calling loadSummaryForWidget")
            loadSummaryForWidget()
        } else {
            Log.i(TAG, "updateWidgets: summary not needed (both balance+incomeExpense hidden)")
            null
        }
        Log.i(TAG, "updateWidgets: summary fetch done — result=${summary != null}")

        withContext(Dispatchers.Main) {
            appWidgetIds.forEach { widgetId ->
                val views = buildRemoteViews(
                    context = context,
                    newMessagesCount = newMessagesCount,
                    balanceText = when {
                        !showBalance -> null
                        summary != null -> summary.balance
                        else -> "Balance unavailable"
                    },
                    incomeExpenseText = when {
                        !showIncomeExpense -> null
                        summary != null -> summary.incomeExpense
                        else -> "Income/expenses unavailable"
                    },
                    showSmsButton = showSmsButton,
                    isLoading = false
                )
                appWidgetManager.updateAppWidget(widgetId, views)
            }
            Log.i(TAG, "updateWidgets: final state pushed — balance=${showBalance} incomeExpense=${showIncomeExpense} smsBtn=${showSmsButton}")
        }
    }
}

private fun buildRemoteViews(
    context: Context,
    newMessagesCount: Int,
    balanceText: String?,
    incomeExpenseText: String?,
    showSmsButton: Boolean,
    isLoading: Boolean
): RemoteViews {
    return RemoteViews(context.packageName, R.layout.widget_home_summary).apply {
        setTextViewText(R.id.widget_title, "Bajeti")
        setTextViewText(R.id.widget_new_messages, "New messages: $newMessagesCount")

        if (balanceText != null) {
            setViewVisibility(R.id.widget_balance, View.VISIBLE)
            setTextViewText(R.id.widget_balance, balanceText)
        } else {
            setViewVisibility(R.id.widget_balance, View.GONE)
        }

        if (incomeExpenseText != null) {
            setViewVisibility(R.id.widget_income_expense, View.VISIBLE)
            setTextViewText(R.id.widget_income_expense, incomeExpenseText)
        } else {
            setViewVisibility(R.id.widget_income_expense, View.GONE)
        }

        setViewVisibility(
            R.id.widget_add_all_button,
            if (showSmsButton && !isLoading) View.VISIBLE else View.GONE
        )

        val refreshIntent = Intent(context, HomeScreenWidgetProvider::class.java).apply {
            action = WIDGET_ACTION_REFRESH
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context, 101, refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        setOnClickPendingIntent(R.id.widget_refresh_button, refreshPendingIntent)

        val addAllIntent = Intent(context, HomeScreenWidgetProvider::class.java).apply {
            action = WIDGET_ACTION_ADD_ALL
        }
        val addAllPendingIntent = PendingIntent.getBroadcast(
            context, 102, addAllIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        setOnClickPendingIntent(R.id.widget_add_all_button, addAllPendingIntent)

        val openAppIntent = Intent(context, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            context, 103, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
    }
}

private suspend fun loadSummaryForWidget(): WidgetSummaryData? {
    Log.i(TAG, "loadSummaryForWidget: waiting for Clerk init…")
    val token = getWidgetJwtToken()
    if (token == null) {
        Log.w(TAG, "loadSummaryForWidget: no token — returning null")
        return null
    }
    Log.i(TAG, "loadSummaryForWidget: token obtained, fetching /api/summary")
    val month = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
    return runCatching {
        val connection = (URL("$WIDGET_BASE_URL/api/summary?month=$month&trendMonths=1").openConnection() as HttpURLConnection)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val responseCode = connection.responseCode
        Log.i(TAG, "loadSummaryForWidget: response code=$responseCode")
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (responseCode !in 200..299) {
            Log.e(TAG, "loadSummaryForWidget: non-2xx response body=${rawBody.take(200)}")
            return@runCatching null
        }
        val json = JSONObject(rawBody)
        val current = json.optJSONObject("currentMonth") ?: run {
            Log.e(TAG, "loadSummaryForWidget: missing 'currentMonth' in response")
            return@runCatching null
        }
        val income = current.optDouble("income", 0.0)
        val expenses = current.optDouble("expenses", 0.0)
        val balance = current.optDouble("balance", 0.0)
        Log.i(TAG, "loadSummaryForWidget: income=$income expenses=$expenses balance=$balance")
        WidgetSummaryData(
            balance = "Balance: ${"%,.0f".format(balance)}",
            incomeExpense = "Income: ${"%,.0f".format(income)}  |  Expenses: ${"%,.0f".format(expenses)}"
        )
    }.getOrElse { e ->
        Log.e(TAG, "loadSummaryForWidget: exception", e)
        null
    }
}

private suspend fun importAllNewMessagesFromWatchedSenders(context: Context): String {
    val watchedSenders = loadWatchedSendersForWidget(context)
    if (watchedSenders.isEmpty()) {
        Log.w(TAG, "import: no watched senders configured")
        return "No watched senders"
    }
    if (!hasSmsPermission(context)) {
        Log.w(TAG, "import: READ_SMS permission not granted")
        return "SMS permission required"
    }

    Log.i(TAG, "import: fetching JWT token…")
    val token = getWidgetJwtToken()
    if (token == null) {
        Log.w(TAG, "import: no JWT — Clerk session missing or token fetch failed")
        return "Sign in required — open the app once so your session loads"
    }
    var imported = 0
    var failedSenders = 0

    watchedSenders.forEach { sender ->
        val allMessages = loadDeviceSmsMessagesForSenderForWidget(context, sender)
        val lastSyncedId = loadLastSyncedSmsIdForWidget(context, sender)
        val newMessages = allMessages.filter { it.id > lastSyncedId }.sortedBy { it.id }
        Log.i(
            TAG,
            "import: sender=$sender onDevice=${allMessages.size} lastSyncedId=$lastSyncedId new=${newMessages.size}"
        )
        if (newMessages.isEmpty()) return@forEach

        val batches = newMessages.chunked(WIDGET_BATCH_SIZE)
        var latestSyncedId = lastSyncedId
        var senderFailed = false

        for ((batchIndex, batch) in batches.withIndex()) {
            Log.i(TAG, "import: sender=$sender posting batch ${batchIndex + 1}/${batches.size} size=${batch.size}")
            val success = importSmsBulkForWidget(token, batch.map { it.body })
            if (!success) {
                Log.e(TAG, "import: bulk API failed for sender=$sender batch=${batchIndex + 1}")
                senderFailed = true
                break
            }
            imported += batch.size
            latestSyncedId = batch.lastOrNull()?.id ?: latestSyncedId
        }

        if (senderFailed) {
            failedSenders += 1
        } else if (latestSyncedId > lastSyncedId) {
            saveLastSyncedSmsIdForWidget(context, sender, latestSyncedId)
            saveLastSyncedAtMillisForWidget(context, sender, System.currentTimeMillis())
            Log.i(TAG, "import: saved lastSyncedId=$latestSyncedId for sender=$sender")
        }
    }

    val result = if (failedSenders == 0) {
        "Imported $imported new messages"
    } else {
        "Imported $imported messages ($failedSenders sender(s) failed)"
    }
    Log.i(TAG, "import: complete — $result")
    return result
}

private suspend fun importSmsBulkForWidget(token: String, messages: List<String>): Boolean {
    if (messages.isEmpty()) return true
    return runCatching {
        val connection = (URL("$WIDGET_BASE_URL/api/sms/bulk").openConnection() as HttpURLConnection)
        connection.requestMethod = "POST"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")
        connection.doOutput = true

        val payload = JSONObject().apply {
            put("messages", JSONArray(messages))
            put("timestamp", System.currentTimeMillis())
            put("includeFeeInExpense", false)
        }
        connection.outputStream.use { output ->
            output.write(payload.toString().toByteArray(Charsets.UTF_8))
        }
        val code = connection.responseCode
        if (code !in 200..299) {
            val err = runCatching {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.getOrDefault("")
            Log.e(TAG, "importSmsBulk: HTTP $code body=${err.take(200)}")
        }
        code in 200..299
    }.getOrDefault(false)
}

private fun countNewMessages(context: Context, watchedSenders: List<String>): Int {
    if (!hasSmsPermission(context)) return 0
    var total = 0
    watchedSenders.forEach { sender ->
        val lastSynced = loadLastSyncedSmsIdForWidget(context, sender)
        val projection = arrayOf(Telephony.Sms._ID)
        val selection = "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms._ID} > ?"
        val selectionArgs = arrayOf(sender, lastSynced.toString())
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                total += cursor.count
            }
        }
    }
    return total
}

private suspend fun getWidgetJwtToken(): String? {
    Log.i(TAG, "getWidgetJwtToken: waiting for Clerk.isInitialized…")
    val initialized = withTimeoutOrNull(8_000L) {
        Clerk.isInitialized.first { it }
    } != null
    if (!initialized) {
        Log.w(TAG, "getWidgetJwtToken: Clerk.isInitialized timed out after 8s")
        return null
    }
    if (Clerk.session == null) {
        Log.w(TAG, "getWidgetJwtToken: Clerk.session is null — user signed out?")
        return null
    }
    Log.i(TAG, "getWidgetJwtToken: session found, calling fetchToken")
    var token: String? = null
    Clerk.session?.fetchToken()
        ?.onSuccess {
            token = it.jwt
            Log.i(TAG, "getWidgetJwtToken: fetchToken ok (jwt length=${it.jwt.length})")
        }
        ?.onFailure {
            token = null
            Log.e(TAG, "getWidgetJwtToken: fetchToken failed", it.throwable)
        }
    if (token == null) {
        Log.w(TAG, "getWidgetJwtToken: token is null after fetchToken")
    }
    return token
}

// ── Preference loaders ────────────────────────────────────────────────────────

private fun loadShowBalanceInWidget(context: Context): Boolean =
    context.getSharedPreferences(HOME_WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean(PREF_SHOW_BALANCE, true)

private fun loadShowIncomeExpenseInWidget(context: Context): Boolean =
    context.getSharedPreferences(HOME_WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean(PREF_SHOW_INCOME_EXPENSE, true)

private fun loadShowSmsBtnInWidget(context: Context): Boolean =
    context.getSharedPreferences(HOME_WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean(PREF_SHOW_SMS_BUTTON, true)

private fun loadWatchedSendersForWidget(context: Context): List<String> =
    context.getSharedPreferences("sms_watch_prefs", Context.MODE_PRIVATE)
        .getStringSet("watched_senders", emptySet())
        .orEmpty()
        .filter { it.isNotBlank() }
        .sorted()

private fun loadDeviceSmsMessagesForSenderForWidget(context: Context, sender: String): List<WidgetSmsMessage> {
    if (!hasSmsPermission(context)) return emptyList()
    val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY)
    val selection = "${Telephony.Sms.ADDRESS} = ?"
    val selectionArgs = arrayOf(sender)
    val messages = mutableListOf<WidgetSmsMessage>()
    runCatching {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${Telephony.Sms.DATE} DESC"
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndex(Telephony.Sms._ID)
            val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
            if (idIndex < 0 || bodyIndex < 0) return@use
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val body = cursor.getString(bodyIndex)?.trim().orEmpty()
                if (body.isNotBlank()) {
                    messages.add(WidgetSmsMessage(id = id, body = body))
                }
            }
        }
    }
    return messages
}

private fun hasSmsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

private fun loadLastSyncedSmsIdForWidget(context: Context, sender: String): Long =
    context.getSharedPreferences("sms_sync_prefs", Context.MODE_PRIVATE)
        .getLong("last_synced_sms_id_${sender.trim().lowercase()}", -1L)

private fun saveLastSyncedSmsIdForWidget(context: Context, sender: String, smsId: Long) {
    context.getSharedPreferences("sms_sync_prefs", Context.MODE_PRIVATE)
        .edit()
        .putLong("last_synced_sms_id_${sender.trim().lowercase()}", smsId)
        .apply()
}

private fun saveLastSyncedAtMillisForWidget(context: Context, sender: String, timestampMillis: Long) {
    context.getSharedPreferences("sms_sync_prefs", Context.MODE_PRIVATE)
        .edit()
        .putLong("last_synced_sms_at_${sender.trim().lowercase()}", timestampMillis)
        .apply()
}

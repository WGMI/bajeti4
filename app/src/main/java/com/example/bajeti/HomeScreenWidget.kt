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
private const val PREF_SHOW_SUMMARY = "show_summary"
private const val WIDGET_BASE_URL = "https://bajeti-v2.vercel.app"
private const val WIDGET_BATCH_SIZE = 100
private const val TAG = "BajetiWidget"

class HomeScreenWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        Log.i(TAG, "onReceive action=$action")
        when (action) {
            WIDGET_ACTION_REFRESH -> {
                Log.i(TAG, "refresh: updating widgets")
                updateAllWidgets(context)
            }
            WIDGET_ACTION_ADD_ALL -> {
                Log.i(TAG, "add_all: starting async work")
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val result = importAllNewMessagesFromWatchedSenders(context)
                        Log.i(TAG, "add_all: finished: $result")
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context.applicationContext, result, Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "add_all: failed", e)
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
                        Log.i(TAG, "add_all: widget refresh + goAsync finished")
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
            Log.i(TAG, "updateAllWidgets: idCount=${ids.size}")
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
    val showSummary = loadShowSummaryInWidget(context)
    val watchedSenders = loadWatchedSendersForWidget(context)
    val newMessagesCount = countNewMessages(context, watchedSenders)
    Log.i(
        TAG,
        "updateWidgets: senders=${watchedSenders.size} newMessages=$newMessagesCount " +
            "smsPerm=${hasSmsPermission(context)}"
    )

    CoroutineScope(Dispatchers.IO).launch {
        val summaryText = if (showSummary) loadSummaryTextForWidget() else null
        withContext(Dispatchers.Main) {
            appWidgetIds.forEach { widgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_home_summary).apply {
                    setTextViewText(R.id.widget_title, "Bajeti")
                    setTextViewText(R.id.widget_new_messages, "New messages: $newMessagesCount")
                    setTextViewText(
                        R.id.widget_summary,
                        summaryText ?: "Summary hidden in Settings"
                    )

                    val refreshIntent = Intent(context, HomeScreenWidgetProvider::class.java).apply {
                        action = WIDGET_ACTION_REFRESH
                    }
                    val refreshPendingIntent = PendingIntent.getBroadcast(
                        context,
                        101,
                        refreshIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    setOnClickPendingIntent(R.id.widget_refresh_button, refreshPendingIntent)

                    val addAllIntent = Intent(context, HomeScreenWidgetProvider::class.java).apply {
                        action = WIDGET_ACTION_ADD_ALL
                    }
                    val addAllPendingIntent = PendingIntent.getBroadcast(
                        context,
                        102,
                        addAllIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    setOnClickPendingIntent(R.id.widget_add_all_button, addAllPendingIntent)

                    val openAppIntent = Intent(context, MainActivity::class.java)
                    val openAppPendingIntent = PendingIntent.getActivity(
                        context,
                        103,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
                }
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}

private suspend fun loadSummaryTextForWidget(): String {
    val month = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
    val token = getWidgetJwtToken() ?: return "Sign in to view summary"
    return runCatching {
        val connection = (URL("$WIDGET_BASE_URL/api/summary?month=$month&trendMonths=1").openConnection() as HttpURLConnection)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val responseCode = connection.responseCode
        val rawBody = runCatching {
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (responseCode !in 200..299) {
            return@runCatching "Summary unavailable"
        }
        val json = JSONObject(rawBody)
        val current = json.optJSONObject("currentMonth") ?: return@runCatching "Summary unavailable"
        val income = current.optDouble("income", 0.0)
        val expenses = current.optDouble("expenses", 0.0)
        val balance = current.optDouble("balance", 0.0)
        "Income: ${"%,.0f".format(income)} | Expenses: ${"%,.0f".format(expenses)} | Balance: ${"%,.0f".format(balance)}"
    }.getOrDefault("Summary unavailable")
}

private suspend fun importAllNewMessagesFromWatchedSenders(context: Context): String {
    val watchedSenders = loadWatchedSendersForWidget(context)
    if (watchedSenders.isEmpty()) {
        Log.w(TAG, "import: no watched senders")
        return "No watched senders"
    }
    if (!hasSmsPermission(context)) {
        Log.w(TAG, "import: READ_SMS not granted")
        return "SMS permission required"
    }

    val token = getWidgetJwtToken()
    if (token == null) {
        Log.w(TAG, "import: no JWT (Clerk session missing or token fetch failed)")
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
            "import sender=$sender onDevice=${allMessages.size} lastSyncedId=$lastSyncedId new=${newMessages.size}"
        )
        if (newMessages.isEmpty()) return@forEach

        val batches = newMessages.chunked(WIDGET_BATCH_SIZE)
        var latestSyncedId = lastSyncedId
        var senderFailed = false

        for (batch in batches) {
            val bodyList = batch.map { it.body }
            val success = importSmsBulkForWidget(token, bodyList)
            if (!success) {
                Log.e(TAG, "import: bulk API failed for sender=$sender batchSize=${batch.size}")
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

    return if (failedSenders == 0) {
        "Imported $imported new messages"
    } else {
        "Imported $imported messages ($failedSenders sender(s) failed)"
    }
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
            Log.e(TAG, "bulk import HTTP $code bodySnippet=${err.take(200)}")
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
    val initialized = withTimeoutOrNull(8_000L) {
        Clerk.isInitialized.first { it }
    } != null
    if (!initialized) {
        Log.w(TAG, "Clerk.isInitialized did not become true within timeout")
        return null
    }
    if (Clerk.session == null) {
        Log.w(TAG, "Clerk.session is null after init (signed out?)")
        return null
    }
    var token: String? = null
    Clerk.session?.fetchToken()
        ?.onSuccess {
            token = it.jwt
            Log.i(TAG, "fetchToken ok (jwt length=${it.jwt.length})")
        }
        ?.onFailure {
            token = null
            Log.e(TAG, "fetchToken failed", it.throwable)
        }
    if (token == null) {
        Log.w(TAG, "fetchToken returned null jwt")
    }
    return token
}

private fun loadShowSummaryInWidget(context: Context): Boolean {
    return context.getSharedPreferences(HOME_WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean(PREF_SHOW_SUMMARY, true)
}

private fun loadWatchedSendersForWidget(context: Context): List<String> {
    return context.getSharedPreferences("sms_watch_prefs", Context.MODE_PRIVATE)
        .getStringSet("watched_senders", emptySet())
        .orEmpty()
        .filter { it.isNotBlank() }
        .sorted()
}

private data class WidgetSmsMessage(
    val id: Long,
    val body: String
)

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

private fun hasSmsPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun loadLastSyncedSmsIdForWidget(context: Context, sender: String): Long {
    return context.getSharedPreferences("sms_sync_prefs", Context.MODE_PRIVATE)
        .getLong("last_synced_sms_id_${sender.trim().lowercase()}", -1L)
}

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

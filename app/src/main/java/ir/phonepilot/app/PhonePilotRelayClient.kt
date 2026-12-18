package ir.phonepilot.app

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Foreground-session-only relay client. Credentials are kept in memory and never persisted. */
class PhonePilotRelayClient(
    private val onMessage: (JSONObject) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "phonepilot-relay-retry").apply { isDaemon = true }
    }

    @Volatile private var socket: WebSocket? = null
    @Volatile private var shouldReconnect = false
    @Volatile private var baseUrl: String? = null
    @Volatile private var deviceId: String? = null
    @Volatile private var token: String? = null
    private var retryAttempt = 0
    private var retryTask: ScheduledFuture<*>? = null

    @Synchronized
    fun connect(baseUrl: String, deviceId: String, token: String) {
        disconnect()
        val clean = baseUrl.trim().removeSuffix("/")
        require(clean.startsWith("wss://")) { "اتصال امن فقط با wss:// مجاز است." }
        require(deviceId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) { "شناسه دستگاه معتبر نیست." }
        require(token.length >= 24) { "توکن باید حداقل ۲۴ نویسه باشد." }
        this.baseUrl = clean
        this.deviceId = deviceId
        this.token = token
        retryAttempt = 0
        shouldReconnect = true
        openSocket()
    }

    @Synchronized
    private fun openSocket() {
        if (!shouldReconnect || socket != null) return
        val url = baseUrl ?: return
        val id = deviceId ?: return
        val secret = token ?: return
        val request = Request.Builder()
            .url("$url/v1/connect?device=$id&role=phone")
            .header("Authorization", "Bearer $secret")
            .build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(this@PhonePilotRelayClient) {
                    if (!shouldReconnect) { webSocket.close(1000, "cancelled"); return }
                    retryAttempt = 0
                }
                onStatus("اتصال امن برقرار شد.")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try { onMessage(JSONObject(text)) } catch (_: Exception) {
                    onStatus("پیام نامعتبر از سرور دریافت شد.")
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                onStatus("سرور در حال بستن اتصال است.")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(this@PhonePilotRelayClient) {
                    if (socket === webSocket) socket = null
                    if (code == 4429) {
                        shouldReconnect = false
                        clearCredentials()
                        onStatus("به دلیل ارسال بیش از حد درخواست‌ها اتصال محدود شد؛ پس از بررسی دوباره وصل شوید.")
                    } else {
                        scheduleReconnect("اتصال قطع شد.")
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@PhonePilotRelayClient) {
                    if (socket === webSocket) socket = null
                    val statusCode = response?.code
                    if (statusCode == 400 || statusCode == 401 || statusCode == 403) {
                        shouldReconnect = false
                        clearCredentials()
                        onStatus("احراز هویت یا اطلاعات اتصال رد شد؛ توکن و شناسه را بررسی کنید.")
                    } else {
                        scheduleReconnect("خطای اتصال: ${t.message ?: "نامشخص"}")
                    }
                }
            }
        })
    }

    @Synchronized
    private fun scheduleReconnect(status: String) {
        if (!shouldReconnect || retryTask?.isDone == false) return
        retryAttempt++
        val delaySeconds = minOf(60L, 2L shl minOf(retryAttempt - 1, 5))
        onStatus("$status تلاش مجدد تا $delaySeconds ثانیه دیگر.")
        retryTask = scheduler.schedule({
            synchronized(this) {
                retryTask = null
                if (shouldReconnect && socket == null) openSocket()
            }
        }, delaySeconds, TimeUnit.SECONDS)
    }

    fun send(value: JSONObject): Boolean = socket?.send(value.toString()) ?: false

    fun sendScreen(jpeg: ByteArray): Boolean {
        if (jpeg.size > 900_000) return false
        val message = JSONObject()
            .put("type", "screen")
            .put("encoding", "base64")
            .put("mime", "image/jpeg")
            .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        return send(message)
    }

    fun sendUiState(text: String): Boolean = send(
        JSONObject().put("type", "ui_state").put("text", text.take(30_000))
    )

    @Synchronized
    fun disconnect() {
        shouldReconnect = false
        retryTask?.cancel(false)
        retryTask = null
        socket?.close(1000, "user_disconnected")
        socket = null
        clearCredentials()
        retryAttempt = 0
    }

    /** Permanently release retry resources when the owning Activity discards this client. */
    @Synchronized
    fun close() {
        disconnect()
        scheduler.shutdownNow()
    }

    private fun clearCredentials() {
        token = null
        baseUrl = null
        deviceId = null
    }
}

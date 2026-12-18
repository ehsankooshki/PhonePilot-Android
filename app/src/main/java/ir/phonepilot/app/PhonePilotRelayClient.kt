package ir.phonepilot.app

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Foreground-session-only relay client. Credentials are never persisted by this class. */
class PhonePilotRelayClient(
    private val onMessage: (JSONObject) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    @Volatile private var socket: WebSocket? = null

    @Synchronized
    fun connect(baseUrl: String, deviceId: String, token: String) {
        disconnect()
        val clean = baseUrl.trim().removeSuffix("/")
        require(clean.startsWith("wss://")) { "اتصال امن فقط با wss:// مجاز است." }
        require(deviceId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) { "شناسه دستگاه معتبر نیست." }
        require(token.length >= 24) { "توکن باید حداقل ۲۴ نویسه باشد." }
        val request = Request.Builder()
            .url("$clean/v1/connect?device=$deviceId&role=phone")
            .header("Authorization", "Bearer $token")
            .build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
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
                if (socket === webSocket) socket = null
                onStatus("اتصال قطع شد.")
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket === webSocket) socket = null
                onStatus("خطای اتصال: ${t.message ?: "نامشخص"}")
            }
        })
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
        socket?.close(1000, "user_disconnected")
        socket = null
    }
}

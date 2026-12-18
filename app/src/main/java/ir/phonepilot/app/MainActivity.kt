package ir.phonepilot.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Base64
import org.json.JSONObject
import java.util.UUID
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var appList: LinearLayout
    private lateinit var preview: ImageView
    private lateinit var snapshot: TextView
    private val requestSpeech = 410
    private val requestCapture = 411
    private var receiverRegistered = false
    private lateinit var relayUrl: EditText
    private lateinit var deviceId: EditText
    private lateinit var relayToken: EditText
    private var relayClient: PhonePilotRelayClient? = null
    private var lastFrameSentAt = 0L
    private val pendingRemoteRequests = mutableSetOf<String>()

    private val frameReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val bytes = intent?.getByteArrayExtra(ScreenCaptureService.EXTRA_FRAME) ?: return
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            preview.setImageBitmap(bitmap)
            status.text = if (relayClient == null) "مشاهده صفحه فعال است؛ تصویر فقط محلی نمایش داده می‌شود." else "مشاهده صفحه فعال است؛ ارسال تصویر به اتصال امن فعال است."
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameSentAt >= 1000) {
                lastFrameSentAt = now
                relayClient?.sendScreen(bytes)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,20,20,16); layoutParams=ViewGroup.LayoutParams(-1,-1) }
        root.addView(TextView(this).apply { text="PhonePilot"; textSize=28f; gravity=Gravity.CENTER })
        status = TextView(this).apply { text="مشاهده و کنترل فقط با اجازه شما انجام می‌شود."; textSize=14f; setPadding(0,10,0,10) }
        root.addView(status)
        root.addView(TextView(this).apply { text="اتصال امن به سرور واسط (اطلاعات فقط تا زمان بستن برنامه در حافظه می‌ماند)"; textSize=16f; setPadding(0,8,0,4) })
        relayUrl = EditText(this).apply { hint="آدرس سرور، مانند wss://relay.example.com"; setSingleLine(true) }
        root.addView(relayUrl)
        val savedDeviceId = getSharedPreferences("phonepilot_device", MODE_PRIVATE).getString("device_id", null)
            ?: UUID.randomUUID().toString().replace("-", "").also { getSharedPreferences("phonepilot_device", MODE_PRIVATE).edit().putString("device_id", it).apply() }
        deviceId = EditText(this).apply { hint="شناسه این گوشی"; setSingleLine(true); setText(savedDeviceId) }
        root.addView(deviceId)
        relayToken = EditText(this).apply { hint="توکن اتصال (در گوشی ذخیره نمی‌شود)"; setSingleLine(true); inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        root.addView(relayToken)
        root.addView(button("اتصال امن گوشی") { connectRelay() })
        root.addView(button("قطع اتصال سرور") { relayClient?.disconnect(); relayClient=null; status.text="اتصال سرور قطع شد." })
        root.addView(button("ارسال وضعیت فعلی صفحه") { sendUiState() })
        root.addView(button("فعال‌سازی سرویس دسترس‌پذیری") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        root.addView(button("شروع مشاهده صفحه گوشی") { requestCapture() })
        root.addView(button("توقف مشاهده صفحه") { stopCapture() })
        root.addView(button("خواندن متن قابل‌دسترسی صفحه") { snapshot.text=PhonePilotAccessibilityService.getScreenText(); snapshot.visibility=View.VISIBLE })
        root.addView(button("فرمان صوتی فارسی") { voice() })
        root.addView(button("خانه") { PhonePilotAccessibilityService.performGlobalAction(2) })
        root.addView(button("برگشت") { PhonePilotAccessibilityService.performGlobalAction(1) })
        root.addView(button("اسکرول پایین") { PhonePilotAccessibilityService.scroll(false) })
        root.addView(button("اسکرول بالا") { PhonePilotAccessibilityService.scroll(true) })
        root.addView(button("توقف اضطراری") {
            android.app.AlertDialog.Builder(this).setTitle("توقف PhonePilot")
                .setMessage("مشاهده و سرویس کنترل متوقف شود؟")
                .setNegativeButton("انصراف",null).setPositiveButton("توقف") { _,_ -> stopCapture(); PhonePilotAccessibilityService.stop(); status.text="سرویس متوقف شد." }.show()
        })
        root.addView(TextView(this).apply { text="پیش‌نمایش صفحه"; textSize=18f; setPadding(0,12,0,5) })
        preview=ImageView(this).apply { adjustViewBounds=true; scaleType=ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0xFFECEFF1.toInt()); minimumHeight=160 }
        root.addView(preview,LinearLayout.LayoutParams(-1,190))
        snapshot=TextView(this).apply { textSize=11f; visibility=View.GONE; setPadding(0,8,0,8) }
        val scroll=ScrollView(this)
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        body.addView(snapshot)
        body.addView(TextView(this).apply { text="برنامه‌های نصب‌شده"; textSize=18f; setPadding(0,12,0,6) })
        appList=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        body.addView(appList); scroll.addView(body)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        loadApps()
        val filter=IntentFilter(ScreenCaptureService.ACTION_FRAME)
        if (Build.VERSION.SDK_INT>=33) registerReceiver(frameReceiver,filter,Context.RECEIVER_NOT_EXPORTED) else {
            @Suppress("DEPRECATION") registerReceiver(frameReceiver,filter)
        }
        receiverRegistered=true
    }

    private fun button(label:String, action:()->Unit)=Button(this).apply { text=label; setOnClickListener { action() } }

    private fun connectRelay() {
        val url = relayUrl.text.toString().trim()
        val id = deviceId.text.toString().trim()
        val token = relayToken.text.toString()
        try {
            relayClient?.disconnect()
            relayClient = PhonePilotRelayClient(
                onMessage = { message -> runOnUiThread { handleRelayMessage(message) } },
                onStatus = { value -> runOnUiThread { status.text = value } }
            ).also { it.connect(url, id, token) }
            status.text = "درخواست اتصال ارسال شد؛ منتظر پاسخ سرور..."
            relayToken.text.clear()
        } catch (e: Exception) {
            relayClient = null
            status.text = e.message ?: "اطلاعات اتصال معتبر نیست."
        }
    }

    private fun sendUiState() {
        val text = PhonePilotAccessibilityService.getScreenText()
        snapshot.text = text
        snapshot.visibility = View.VISIBLE
        val sent = relayClient?.sendUiState(text) ?: false
        status.text = if (sent) "وضعیت صفحه به سرور متصل ارسال شد." else "اتصال برقرار نیست یا ارسال انجام نشد."
    }

    private fun handleRelayMessage(message: JSONObject) {
        when (message.optString("type")) {
            "connected" -> {
                status.text = "گوشی به سرور وصل شد؛ ارسال صفحه فقط در زمان فعال بودن مشاهده انجام می‌شود."
                sendUiState()
            }
            "get_state" -> sendUiState()
            "approval_required" -> showActionApproval(message)
            "error" -> status.text = "خطای سرور: " + message.optString("error")
        }
    }

    private fun showActionApproval(message: JSONObject) {
        val requestId = message.optString("request_id")
        val action = message.optJSONObject("action")
        if (action == null || !requestId.matches(Regex("[A-Za-z0-9_-]{8,80}")) || !isRemoteActionSafe(action) || !pendingRemoteRequests.add(requestId)) {
            relayClient?.send(JSONObject().put("type","approval_result").put("request_id",requestId.take(80)).put("approved",false).put("reason","invalid_or_duplicate_request"))
            return
        }
        val description = describeAction(action)
        runOnUiThread {
            android.app.AlertDialog.Builder(this)
                .setTitle("درخواست کنترل گوشی")
                .setMessage("این عملیات از راه دور درخواست شده است:\n" + description + "\n\nفقط در صورت اطمینان تأیید کنید.")
                .setNegativeButton("رد کردن") { _, _ ->
                    pendingRemoteRequests.remove(requestId)
                    relayClient?.send(JSONObject().put("type","approval_result").put("request_id",requestId).put("approved",false))
                }
                .setPositiveButton("تأیید و اجرا") { _, _ ->
                    pendingRemoteRequests.remove(requestId)
                    val ok = executeRemoteAction(action)
                    relayClient?.send(JSONObject().put("type","action_result").put("request_id",requestId).put("success",ok))
                    status.text = if (ok) "عملیات تأییدشده اجرا شد." else "عملیات پشتیبانی نمی‌شود یا اجرا نشد."
                }
                .setOnCancelListener {
                    pendingRemoteRequests.remove(requestId)
                    relayClient?.send(JSONObject().put("type","approval_result").put("request_id",requestId).put("approved",false))
                }.show()
        }
    }

    private fun describeAction(action: JSONObject): String = when (action.optString("kind")) {
        "back" -> "بازگشت به صفحه قبل"
        "home" -> "رفتن به صفحه اصلی گوشی"
        "tap" -> "لمس مختصات " + action.optDouble("x") + ", " + action.optDouble("y")
        "swipe" -> "کشیدن صفحه"
        "click_text" -> "انتخاب متن: " + action.optString("text")
        "type_text" -> "وارد کردن متن: " + action.optString("text")
        "launch_app" -> "باز کردن برنامه با شناسه " + action.optString("package_name")
        else -> "عملیات ناشناخته: " + action.optString("kind")
    }

    private fun isRemoteActionSafe(action: JSONObject): Boolean {
        val metrics = resources.displayMetrics
        fun validPoint(x: Double, y: Double) =
            x.isFinite() && y.isFinite() && x >= 0.0 && y >= 0.0 &&
                x < metrics.widthPixels.toDouble() && y < metrics.heightPixels.toDouble()
        return when (action.optString("kind")) {
            "back", "home" -> true
            "tap" -> action.has("x") && action.has("y") && validPoint(action.optDouble("x", Double.NaN), action.optDouble("y", Double.NaN))
            "swipe" -> validPoint(action.optDouble("from_x", Double.NaN), action.optDouble("from_y", Double.NaN)) &&
                validPoint(action.optDouble("to_x", Double.NaN), action.optDouble("to_y", Double.NaN)) &&
                action.optLong("duration_ms", 350L) in 80L..2000L
            "type_text" -> action.optString("text").isNotEmpty() && action.optString("text").length <= 500
            "click_text" -> action.optString("text").isNotBlank() && action.optString("text").length <= 120
            "launch_app" -> action.optString("package_name").matches(Regex("[A-Za-z0-9_.]{3,200}"))
            else -> false
        }
    }

    private fun executeRemoteAction(action: JSONObject): Boolean = try {
        when (action.optString("kind")) {
            "back" -> PhonePilotAccessibilityService.perform(PhoneAction.Back)
            "home" -> PhonePilotAccessibilityService.perform(PhoneAction.Home)
            "tap" -> PhonePilotAccessibilityService.perform(PhoneAction.Tap(action.getDouble("x").toFloat(), action.getDouble("y").toFloat()))
            "swipe" -> PhonePilotAccessibilityService.perform(PhoneAction.Swipe(action.getDouble("from_x").toFloat(), action.getDouble("from_y").toFloat(), action.getDouble("to_x").toFloat(), action.getDouble("to_y").toFloat(), action.optLong("duration_ms",350)))
            "click_text" -> PhonePilotAccessibilityService.perform(PhoneAction.ClickText(action.getString("text")))
            "type_text" -> PhonePilotAccessibilityService.perform(PhoneAction.TypeText(action.getString("text")))
            "launch_app" -> PhonePilotAccessibilityService.perform(PhoneAction.LaunchApp(action.getString("package_name")))
            else -> false
        }
    } catch (_: Exception) { false }
    private fun requestCapture() {
        val manager=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(),requestCapture)
    }
    private fun stopCapture() {
        relayClient?.disconnect()
        relayClient = null
        startService(Intent(this,ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
        preview.setImageDrawable(null); status.text="مشاهده صفحه و اتصال راه دور متوقف شد."
    }
    private fun voice() {
        val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE,"fa-IR"); putExtra(RecognizerIntent.EXTRA_PROMPT,"فرمان را بگویید")
        }
        try { startActivityForResult(i,requestSpeech) } catch (_:Exception) { status.text="موتور تشخیص گفتار در دسترس نیست." }
    }

    @Deprecated("Legacy result API kept for broad Android compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode==requestCapture) {
            if (resultCode==RESULT_OK && data!=null) {
                val i=Intent(this,ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE,resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA,data)
                }
                if (Build.VERSION.SDK_INT>=26) startForegroundService(i) else startService(i)
                status.text="مجوز دریافت شد؛ مشاهده صفحه شروع می‌شود."
            } else status.text="مجوز مشاهده صفحه داده نشد."
            return
        }
        if (requestCode==requestSpeech && resultCode==RESULT_OK) {
            val spoken=data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            status.text=if (spoken.isBlank()) "فرمانی دریافت نشد." else "فرمان: $spoken"
            when {
                spoken.contains("خانه")->PhonePilotAccessibilityService.performGlobalAction(2)
                spoken.contains("برگشت")->PhonePilotAccessibilityService.performGlobalAction(1)
                spoken.contains("اسکرول") && spoken.contains("پایین")->PhonePilotAccessibilityService.scroll(false)
                spoken.contains("اسکرول") && spoken.contains("بالا")->PhonePilotAccessibilityService.scroll(true)
                isLaunchCommand(spoken)->if (!launchApp(spoken)) status.append("\nبرنامه پیدا نشد.")
                else->status.append("\nاین فرمان در نسخه فعلی پشتیبانی نمی‌شود.")
            }
        }
    }
    private fun isLaunchCommand(s:String)=listOf("بازکن","اجراکن","بروبه","بازشود").any { normalize(s).contains(it) }
    private fun launchApp(command:String):Boolean {
        val c=normalize(command)
        val aliases=mapOf("تلگرام" to "telegram","واتساپ" to "whatsapp","اینستاگرام" to "instagram","بله" to "bale","ایتا" to "eitaa","روبیکا" to "rubika")
        val hint=aliases.entries.firstOrNull { c.contains(normalize(it.key)) }?.value
        val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val app=packageManager.queryIntentActivities(intent,PackageManager.MATCH_ALL).firstOrNull { info ->
            val label=normalize(info.loadLabel(packageManager).toString())
            val pkg=info.activityInfo.packageName.lowercase(Locale.ROOT)
            (hint!=null && (pkg.contains(hint)||label.contains(hint))) || (label.length>=3 && c.contains(label))
        } ?: return false
        val launch=packageManager.getLaunchIntentForPackage(app.activityInfo.packageName) ?: return false
        startActivity(launch); status.append("\nبرنامه ${app.loadLabel(packageManager)} باز شد."); return true
    }
    private fun normalize(s:String)=s.lowercase(Locale.ROOT).replace('ي','ی').replace('ك','ک').replace("‌","").replace(" ","").replace("را","")
    private fun loadApps() {
        appList.removeAllViews()
        val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps: List<ResolveInfo> = packageManager.queryIntentActivities(intent,PackageManager.MATCH_ALL).sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale("fa")) }
        apps.forEach { info -> appList.addView(button(info.loadLabel(packageManager).toString()) {
            packageManager.getLaunchIntentForPackage(info.activityInfo.packageName)?.let { startActivity(it) }
        }) }
        if (apps.isEmpty()) appList.addView(TextView(this).apply { text="برنامه‌ای پیدا نشد." })
    }
    override fun onDestroy() { relayClient?.disconnect(); relayClient=null; if(receiverRegistered) unregisterReceiver(frameReceiver); super.onDestroy() }
}
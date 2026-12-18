package ir.phonepilot.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var appList: LinearLayout
    private val requestSpeech = 410

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            layoutParams = ViewGroup.LayoutParams(-1, -1)
        }
        val title = TextView(this).apply { text = "PhonePilot"; textSize = 28f; gravity = Gravity.CENTER }
        status = TextView(this).apply {
            text = "کنترل گوشی فقط با اجازه و تأیید شما انجام می‌شود."
            textSize = 14f
            setPadding(0, 16, 0, 16)
        }
        root.addView(title)
        root.addView(status)
        val commandInput = EditText(this).apply {
            hint = "فرمان: بخوان / روی جستجو بزن / بنویس سلام"
            textSize = 15f
            setSingleLine(false)
        }
        root.addView(commandInput, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(actionButton("اجرای فرمان روی صفحه فعلی") {
            val command = commandInput.text?.toString().orEmpty().trim()
            if (command.isBlank()) status.text = "ابتدا فرمان را وارد کن."
            else status.text = PhonePilotAccessibilityService.executeCommand(command)
        })
        root.addView(actionButton("فعال‌سازی سرویس دسترس‌پذیری") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        root.addView(actionButton("فرمان صوتی فارسی") { startVoiceCommand() })
        root.addView(actionButton("خانه") { PhonePilotAccessibilityService.performGlobalAction(AccessibilityServiceActions.HOME) })
        root.addView(actionButton("برگشت") { PhonePilotAccessibilityService.performGlobalAction(AccessibilityServiceActions.BACK) })
        root.addView(actionButton("اسکرول پایین") { PhonePilotAccessibilityService.scroll(false) })
        root.addView(actionButton("اسکرول بالا") { PhonePilotAccessibilityService.scroll(true) })
        root.addView(actionButton("توقف اضطراری سرویس") {
            android.app.AlertDialog.Builder(this)
                .setTitle("توقف PhonePilot")
                .setMessage("سرویس کنترل خاموش شود؟ برای فعال‌سازی مجدد باید به تنظیمات دسترس‌پذیری برگردید.")
                .setNegativeButton("انصراف", null)
                .setPositiveButton("توقف") { _, _ -> PhonePilotAccessibilityService.stop(); status.text = "درخواست توقف سرویس ارسال شد." }
                .show()
        })
        root.addView(TextView(this).apply { text = "برنامه‌های نصب‌شده"; textSize = 19f; setPadding(0, 18, 0, 8) })
        val scroll = ScrollView(this)
        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(appList)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        loadApps()
    }

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(this).apply { text = label; setOnClickListener { action() } }

    private fun startVoiceCommand() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "فرمان را بگویید")
        }
        try { startActivityForResult(intent, requestSpeech) }
        catch (_: Exception) { status.text = "موتور تشخیص گفتار در گوشی در دسترس نیست." }
    }

    @Deprecated("Legacy activity result used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestSpeech && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            status.text = if (spoken.isBlank()) "فرمانی دریافت نشد." else "فرمان دریافت‌شده: $spoken"
            when {
                normalize(spoken).contains("خانه") -> {
                    PhonePilotAccessibilityService.performGlobalAction(AccessibilityServiceActions.HOME)
                    status.append("\nبه صفحه خانه برگشت.")
                }
                normalize(spoken).contains("برگشت") -> {
                    PhonePilotAccessibilityService.performGlobalAction(AccessibilityServiceActions.BACK)
                    status.append("\nیک مرحله برگشت.")
                }
                normalize(spoken).contains("اسکرولپایین") || normalize(spoken).contains("پایینبرو") ->
                    status.append("\n" + PhonePilotAccessibilityService.executeCommand("اسکرول پایین"))
                normalize(spoken).contains("اسکرولبالا") || normalize(spoken).contains("بالابرو") ->
                    status.append("\n" + PhonePilotAccessibilityService.executeCommand("اسکرول بالا"))
                normalize(spoken).contains("بخوان") || normalize(spoken).contains("متنصفحه") ->
                    status.append("\n" + PhonePilotAccessibilityService.executeCommand("بخوان"))
                normalize(spoken).startsWith("روی") && normalize(spoken).endsWith("بزن") -> {
                    val target = spoken.trim().removePrefix("روی").removeSuffix("بزن").trim()
                    status.append("\n" + PhonePilotAccessibilityService.executeCommand("روی $target بزن"))
                }
                normalize(spoken).startsWith("بنویس") -> {
                    val value = spoken.trim().substringAfter("بنویس", "").trim()
                    status.append("\n" + PhonePilotAccessibilityService.executeCommand("بنویس $value"))
                }
                isAppLaunchCommand(spoken) -> {
                    if (!launchAppBySpokenName(spoken)) status.append("\nبرنامه‌ای با این نام پیدا نشد؛ نام برنامه را در فهرست پایین بررسی کن.")
                }
                else -> status.append("\nاین فرمان هنوز پشتیبانی نمی‌شود. نمونه‌ها: «تلگرام رو باز کن»، «بخوان»، «روی جستجو بزن»، «بنویس سلام».")
            }
        }
    }

    private fun isAppLaunchCommand(command: String): Boolean {
        val c = normalize(command)
        return listOf("بازکن", "بازکردن", "بازکنید", "اجراکن", "اجراکردن", "اجراکنید", "بروبه", "بازشود").any { c.contains(it) }
    }

    private fun launchAppBySpokenName(command: String): Boolean {
        val c = normalize(command)
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
        val aliases = mapOf(
            "تلگرام" to listOf("telegram"),
            "واتساپ" to listOf("whatsapp"),
            "اینستاگرام" to listOf("instagram"),
            "بله" to listOf("bale"),
            "ایتا" to listOf("eitaa"),
            "روبیکا" to listOf("rubika"),
            "گپ" to listOf("gap"),
            "سروش" to listOf("soroush")
        )
        val packageHints = aliases.entries.firstOrNull { c.contains(normalize(it.key)) }?.value.orEmpty()
        val match = apps.firstOrNull { info ->
            val label = normalize(info.loadLabel(packageManager).toString())
            val pkg = info.activityInfo.packageName.lowercase(Locale.ROOT)
            packageHints.any { pkg.contains(it) || label.contains(it) } ||
                (label.length >= 3 && c.contains(label))
        } ?: return false
        val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        startActivity(launch)
        status.append("\nبرنامه ${match.loadLabel(packageManager)} باز شد.")
        return true
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace("‌", "")
        .replace(" ", "")
        .replace("را", "")
        .replace("رو", "")

    private fun loadApps() {
        appList.removeAllViews()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps: List<ResolveInfo> = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale("fa")) }
        apps.forEach { info ->
            val button = Button(this).apply {
                text = info.loadLabel(packageManager).toString()
                setOnClickListener {
                    val launch = packageManager.getLaunchIntentForPackage(info.activityInfo.packageName)
                    if (launch != null) startActivity(launch)
                    else Toast.makeText(this@MainActivity, "امکان اجرای این برنامه نیست", Toast.LENGTH_SHORT).show()
                }
            }
            appList.addView(button)
        }
        if (apps.isEmpty()) appList.addView(TextView(this).apply { text = "برنامه‌ای پیدا نشد." })
    }
}

private object AccessibilityServiceActions {
    const val BACK = 1
    const val HOME = 2
}

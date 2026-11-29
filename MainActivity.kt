package com.zynora.assistant

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var fileTask: String? = null
    private var ownerUnlocked by mutableStateOf(false)
    private var ownerMessage by mutableStateOf("মালিক যাচাই করা হচ্ছে…")
    private var promptInProgress = false
    private var pendingAfterAuth: (() -> Unit)? = null

    private val credentialCheck = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            ownerUnlocked = true
            ownerMessage = "মালিক যাচাই সফল।"
            val pending = pendingAfterAuth
            pendingAfterAuth = null
            pending?.invoke()
        } else {
            ownerUnlocked = false
            ownerMessage = "মালিক যাচাই হয়নি। আবার চেষ্টা করো।"
        }
        promptInProgress = false
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val selectedTask = fileTask
            runAfterOwnerAuth {
                when (selectedTask) {
                    "delete" -> deleteSelectedFile(uri)
                    "share" -> shareSelectedFile(uri)
                }
            }
        } else {
            toast("ফাইল নির্বাচন বাতিল হয়েছে। কোনো কাজ করা হয়নি।")
        }
        fileTask = null
    }

    private val speechInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            runAfterOwnerAuth { onVoiceCommand?.invoke(spoken) }
        }
    }

    private var onVoiceCommand: ((String) -> Unit)? = null
    private var backupPassword: String? = null
    private var backupMode: String? = null
    private val exportProfileFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val password = backupPassword
        backupPassword = null
        if (uri != null && password != null) writeProfileBackup(uri, password)
    }
    private val importProfileFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val password = backupPassword
        backupPassword = null
        if (uri != null && password != null) readProfileBackup(uri, password)
    }
    private var speechOutput: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        speechOutput = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speechOutput?.language = Locale("bn", "BD")
            }
        }
        onVoiceCommand = { spoken -> handleCommand(spoken, 5, "তোমার কাজটি মনে করিয়ে দিচ্ছি") }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            if (ownerUnlocked) {
                ZynoraScreen(
                onCommand = { command, minutes, reminder ->
                    handleCommand(command, minutes, reminder)
                },
                onListen = { listenForCommand() },
                onDeleteFile = {
                    fileTask = "delete"
                    pickFile.launch(arrayOf("*/*"))
                },
                onShareFile = {
                    fileTask = "share"
                    pickFile.launch(arrayOf("*/*"))
                },
                onReminder = { minutes, message -> scheduleReminder(minutes, message) },
                    onOpenSettings = { openSettings() },
                    onExportProfile = { password ->
                        backupPassword = password
                        exportProfileFile.launch("ZYNORA_Profile_Backup.zyn")
                    },
                    onImportProfile = { password ->
                        backupPassword = password
                        importProfileFile.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
                    }
                )
            } else {
                OwnerLockScreen(
                    message = ownerMessage,
                    onUnlock = { authenticateOwner() },
                    onDeviceSecurity = { openDeviceSecuritySettings() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        authenticateOwner()
    }

    override fun onStop() {
        ownerUnlocked = false
        super.onStop()
    }

    private fun runAfterOwnerAuth(action: () -> Unit) {
        if (ownerUnlocked) action() else {
            pendingAfterAuth = action
            authenticateOwner()
        }
    }

    private fun authenticateOwner() {
        if (promptInProgress || ownerUnlocked) return
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isDeviceSecure) {
            ownerMessage = "আগে ফোনে Screen Lock (PIN/Pattern/Password) সেট করো। এটি ছাড়া ZYNORA-র মালিক যাচাই নিরাপদ হবে না।"
            return
        }
        if (Build.VERSION.SDK_INT < 29) {
            val credentialIntent = keyguard.createConfirmDeviceCredentialIntent(
                "ZYNORA Owner Verification", "ফোনের PIN/Pattern/Password দিয়ে মালিক যাচাই করো"
            )
            if (credentialIntent != null) {
                promptInProgress = true
                credentialCheck.launch(credentialIntent)
            } else {
                ownerMessage = "এই ফোনে Screen Lock যাচাই পাওয়া যায়নি। Security Settings-এ PIN/Pattern সেট করো।"
            }
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                promptInProgress = false
                ownerUnlocked = true
                ownerMessage = "মালিক যাচাই সফল।"
                val pending = pendingAfterAuth
                pendingAfterAuth = null
                pending?.invoke()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                promptInProgress = false
                ownerUnlocked = false
                ownerMessage = "মালিক যাচাই হয়নি। আবার চেষ্টা করো।"
            }
            override fun onAuthenticationFailed() {
                ownerMessage = "যাচাই মেলেনি। আবার চেষ্টা করো।"
            }
        })
        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ZYNORA Owner Verification")
            .setSubtitle("সমর্থিত হলে Face Unlock বা Fingerprint ব্যবহার করো; নইলে ফোনের PIN/Pattern/Password দাও")
        if (Build.VERSION.SDK_INT >= 30) {
            infoBuilder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else if (Build.VERSION.SDK_INT >= 29) {
            infoBuilder.setDeviceCredentialAllowed(true)
        }
        promptInProgress = true
        try {
            prompt.authenticate(infoBuilder.build())
        } catch (_: Exception) {
            promptInProgress = false
            ownerMessage = "ফোনের Screen Lock দিয়ে যাচাই করা যাচ্ছে না। ফোনের নিরাপত্তা সেটিংস পরীক্ষা করো।"
        }
    }

    private fun openDeviceSecuritySettings() {
        try {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: Exception) {
            toast("Security Settings খোলা যায়নি।")
        }
    }

    private fun handleCommand(raw: String, minutes: Int, reminder: String) {
        val c = raw.trim().lowercase(Locale.ROOT)
        val profileAnswer = answerOwnerDirectory(c)
        if (profileAnswer != null) {
            toast(profileAnswer)
            speechOutput?.speak(profileAnswer, TextToSpeech.QUEUE_FLUSH, null, "zynora_profile_answer")
            return
        }
        when {
            c.isBlank() -> toast("আগে তোমার নির্দেশ বলো বা লিখো।")
            c.contains("setting") || c.contains("সেটিং") -> openSettings()
            c.contains("রিমাইন্ড") || c.contains("মনে কর") || c.contains("remind") -> scheduleReminder(minutes, reminder)
            c.contains("ডিলিট") || c.contains("মুছে") || c.contains("delete") -> {
                fileTask = "delete"
                pickFile.launch(arrayOf("*/*"))
            }
            c.contains("পাঠাও") || c.contains("শেয়ার") || c.contains("send") || c.contains("share") -> {
                fileTask = "share"
                pickFile.launch(arrayOf("*/*"))
            }
            else -> toast("এই নির্দেশটি এখনো বুঝতে পারিনি। একটু অন্যভাবে বলো।")
        }
    }

    // Profile data is read from the encrypted-import result when available; otherwise use the bundled defaults.
    private fun defaultProfile(): JSONObject = JSONObject().apply {
        put("format", "ZYNORA_PROFILE_BACKUP"); put("version", 1)
        put("owner", "আবু বকর ইমন"); put("wife", "সোনালী শেখ"); put("daughter", "ইনিয়া শেখ আজমিরী")
        put("father", "মরহুম রহিম শেখ"); put("mother", "ফারজানা বেগম আলো")
        put("younger_brother", "জোনায়েদ শেখ"); put("step_mother", "শিমু বেগম")
        put("step_mother_home", "শান্তিনগর"); put("cousin_maternal_1", "সাদিয়া জান্নাত মিম")
        put("cousin_maternal_2", "ইয়াসফা নূর"); put("cousin_paternal", "আদিতা")
        put("home_village", "গোয়ালগুননী"); put("post_office", "রিকাবী বাজার")
        put("upazila", "মুন্সিগঞ্জ সদর"); put("district", "মুন্সিগঞ্জ"); put("postcode", "১৫০১")
        put("grandmother_home", "বাসতলা"); put("grandfather_home_name", "মরহুম জান শরীফ মোল্লার বাসা")
        put("in_laws_home", "কালিন্দিপাড়া")
    }

    private fun currentProfile(): JSONObject {
        val saved = getSharedPreferences("zynora_profile_backup", MODE_PRIVATE)
            .getString("imported_profile_json", null)
        return try {
            if (saved.isNullOrBlank()) defaultProfile() else JSONObject(saved).also {
                require(it.optString("format") == "ZYNORA_PROFILE_BACKUP")
            }
        } catch (_: Exception) { defaultProfile() }
    }

    private fun profileJson(): ByteArray = currentProfile().toString(2).toByteArray(Charsets.UTF_8)

    private fun answerOwnerDirectory(command: String): String? {
        val p = currentProfile()
        fun v(key: String) = p.optString(key, "")
        val asksFamily = command.contains("পরিবার") || command.contains("family") || command.contains("সদস্য") || command.contains("কারা আছে")
        val asksWhere = command.contains("কোথায়") || command.contains("কোথায়") || command.contains("বাড়ি") || command.contains("বাড়ি") || command.contains("ঠিকানা")
        val fullAddress = "গ্রাম ${v("home_village")}, ডাকঘর ${v("post_office")}, ${v("upazila")}, জেলা ${v("district")}, পোস্ট কোড ${v("postcode")}."
        return when {
            (command.contains("নানির") || command.contains("নানী") || command.contains("নানি") || command.contains("নানার") || command.contains("নানা")) && asksWhere -> "তোমার নানিবাড়ি ${v("grandmother_home")}, ${v("grandfather_home_name")}।"
            (command.contains("ছোট মা") || command.contains("ছোটমা")) && asksWhere -> "তোমার ছোট মা ${v("step_mother")}র বাড়ি ${v("step_mother_home")}।"
            (command.contains("শ্বশুর") || command.contains("স্ত্রীর বাড়ি") || command.contains("ওয়াইফের বাড়ি")) && asksWhere -> "তোমার শ্বশুরবাড়ি ${v("in_laws_home")}।"
            command.contains("আমার বাড়ি") || command.contains("আমার ঠিকানা") || command.contains("স্থায়ী ঠিকানা") || command.contains("স্থায়ী ঠিকানা") -> "তোমার ঠিকানা: $fullAddress"
            command.contains("ছোট মা") || command.contains("ছোটমা") -> "তোমার ছোট মা হলেন ${v("step_mother")}। তাঁর বাড়ি ${v("step_mother_home")}।"
            command.contains("সাদিয়া") || command.contains("সাদিয়া") -> "তোমার খালাতো বোনের নাম ${v("cousin_maternal_1")}।"
            command.contains("ইয়াসফা") || command.contains("ইয়াসফা") -> "তোমার খালাতো বোনের নাম ${v("cousin_maternal_2")}।"
            command.contains("আদিতা") -> "তোমার মামাতো বোনের নাম ${v("cousin_paternal")}।"
            command.contains("জোনায়েদ") || command.contains("জোনায়েদ") -> "তোমার ছোট ভাইয়ের নাম ${v("younger_brother")}।"
            command.contains("ইনিয়া") || command.contains("ইনিয়া") -> "তোমার মেয়ের নাম ${v("daughter")}।"
            command.contains("সোনালী") || command.contains("সোনালি") || command.contains("wife") || command.contains("স্ত্রী") -> "তোমার স্ত্রীর নাম ${v("wife")}।"
            command.contains("বাবা") || command.contains("পিতার") -> "তোমার বাবার নাম ${v("father")}।"
            command.contains("মা") && !command.contains("ছোট মা") && !command.contains("ছোটমা") -> "তোমার মায়ের নাম ${v("mother")}।"
            command.contains("আমার নাম") || command.contains("owner") || command.contains("মালিক") -> "এই ZYNORA প্রোফাইলের Owner হলেন ${v("owner")}।"
            asksFamily -> "তোমার পরিবারের তথ্য: Owner — ${v("owner")}; স্ত্রী — ${v("wife")}; মেয়ে — ${v("daughter")}; বাবা — ${v("father")}; মা — ${v("mother")}; ছোট ভাই — ${v("younger_brother")}; ছোট মা — ${v("step_mother")}; খালাতো বোন — ${v("cousin_maternal_1")} ও ${v("cousin_maternal_2")}; মামাতো বোন — ${v("cousin_paternal")}।"
            else -> null
        }
    }

    private fun encryptBackup(plain: ByteArray, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val spec = PBEKeySpec(password.toCharArray(), salt, 150_000, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain)
        return byteArrayOf('Z'.code.toByte(), 'Y'.code.toByte(), 'N'.code.toByte(), '1'.code.toByte()) + salt + iv + encrypted
    }

    private fun decryptBackup(data: ByteArray, password: String): ByteArray {
        require(data.size > 32 && data.copyOfRange(0, 4).contentEquals(byteArrayOf(90, 89, 78, 49))) { "এটি ZYNORA backup ফাইল নয়।" }
        val salt = data.copyOfRange(4, 20)
        val iv = data.copyOfRange(20, 32)
        val cipherText = data.copyOfRange(32, data.size)
        val spec = PBEKeySpec(password.toCharArray(), salt, 150_000, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }

    private fun writeProfileBackup(uri: Uri, password: String) {
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(encryptBackup(profileJson(), password)) }
                ?: error("ফাইল লেখা যায়নি")
            toast("Encrypted ZYNORA profile backup তৈরি হয়েছে। অন্য ফোনে import করতে একই password লাগবে।")
        } catch (e: Exception) { toast("Backup তৈরি হয়নি: ${e.message ?: "অজানা সমস্যা"}") }
    }

    private fun readProfileBackup(uri: Uri, password: String) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("ফাইল পড়া যায়নি")
            val json = JSONObject(String(decryptBackup(bytes, password), Charsets.UTF_8))
            require(json.optString("format") == "ZYNORA_PROFILE_BACKUP") { "Backup format সঠিক নয়।" }
            getSharedPreferences("zynora_profile_backup", MODE_PRIVATE).edit().putString("imported_profile_json", json.toString()).apply()
            toast("Profile backup যাচাই করে এই ফোনে import হয়েছে। একই password মনে রেখো।")
        } catch (e: Exception) { toast("Import হয়নি। Password বা ফাইল পরীক্ষা করো। ${e.message ?: ""}") }
    }

    private fun openSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Exception) {
            toast("Settings খোলা যায়নি।")
        }
    }

    private fun listenForCommand() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "ZYNORA-কে নির্দেশ দাও")
        }
        try {
            speechInput.launch(intent)
        } catch (_: Exception) {
            toast("এই ডিভাইসে Speech Recognition পাওয়া যাচ্ছে না।")
        }
    }

    private fun deleteSelectedFile(uri: Uri) {
        // Destructive action always requires a second, explicit confirmation after file selection.
        android.app.AlertDialog.Builder(this)
            .setTitle("ফাইলটি মুছে ফেলবে?")
            .setMessage("তুমি যে ফাইলটি নির্বাচন করেছ, সেটি স্থায়ীভাবে মুছে ফেলার আগে নিশ্চিত করো।")
            .setNegativeButton("বাতিল") { dialog, _ ->
                dialog.dismiss()
                toast("ডিলিট বাতিল হয়েছে। কোনো ফাইল মুছিনি।")
            }
            .setPositiveButton("হ্যাঁ, মুছে ফেলো") { dialog, _ ->
                dialog.dismiss()
                try {
                    val deleted = contentResolver.delete(uri, null, null)
                    toast(if (deleted > 0) "তোমার নিশ্চিত অনুমতিতে নির্বাচিত ফাইল মুছে ফেলা হয়েছে।" else "ফাইলটি মুছতে পারেনি।")
                } catch (e: Exception) {
                    toast("ফাইল মুছতে সমস্যা হয়েছে: ${e.message ?: "অজানা সমস্যা"}")
                }
            }
            .show()
    }

    private fun shareSelectedFile(uri: Uri) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = contentResolver.getType(uri) ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "ZYNORA file", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "কোন অ্যাপে পাঠাবে নির্বাচন করো"))
        } catch (e: Exception) {
            toast("শেয়ার করা যায়নি: ${e.message ?: "অজানা সমস্যা"}")
        }
    }

    private fun scheduleReminder(minutes: Int, message: String) {
        val safeMinutes = minutes.coerceIn(1, 10080)
        try {
            val intent = Intent(this, ReminderReceiver::class.java).putExtra("message", message)
            val pi = PendingIntent.getBroadcast(
                this, (System.currentTimeMillis() % Int.MAX_VALUE).toInt(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + safeMinutes * 60_000L, pi)
            toast("$safeMinutes মিনিট পরের রিমাইন্ডার সেট হয়েছে।")
        } catch (e: Exception) {
            toast("রিমাইন্ডার সেট করা যায়নি: ${e.message ?: "অজানা সমস্যা"}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                "zynora_reminders", "ZYNORA Reminders", NotificationManager.IMPORTANCE_DEFAULT
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        speechOutput?.stop()
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.getStringExtra("message") ?: "তোমার রিমাইন্ডার"
        val notification = Notification.Builder(context, "zynora_reminders")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ZYNORA")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(System.currentTimeMillis().toInt(), notification)
    }
}

@Composable
fun OwnerLockScreen(message: String, onUnlock: () -> Unit, onDeviceSecurity: () -> Unit) {
    MaterialTheme {
        Scaffold { padding ->
            Column(
                Modifier.padding(padding).padding(24.dp).fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text("ZYNORA", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(12.dp))
                Text("OWNER SECURITY • FACE / FINGERPRINT / PIN", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Text(message, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(20.dp))
                Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth()) {
                    Text("Face / Fingerprint / PIN দিয়ে আনলক")
                }
                OutlinedButton(onClick = onDeviceSecurity, modifier = Modifier.fillMaxWidth()) {
                    Text("ফোনের Screen Lock সেট করো")
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "ZYNORA-তে ঢুকতে ফোনের PIN/Pattern/Password বা সমর্থিত বায়োমেট্রিক যাচাই লাগবে। ফোনের PIN অন্য কেউ জানলে বা তার বায়োমেট্রিক ফোনে যোগ করা থাকলে সে-ও যাচাই পাস করতে পারে।",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
fun ZynoraScreen(
    onCommand: (String, Int, String) -> Unit,
    onListen: () -> Unit,
    onDeleteFile: () -> Unit,
    onShareFile: () -> Unit,
    onReminder: (Int, String) -> Unit,
    onOpenSettings: () -> Unit,
    onExportProfile: (String) -> Unit,
    onImportProfile: (String) -> Unit
) {
    var command by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("5") }
    var reminder by remember { mutableStateOf("তোমার কাজটি মনে করিয়ে দিচ্ছি") }
    var status by remember { mutableStateOf("আমি প্রস্তুত। তুমি নির্দেশ দিলে সেই কাজই করব।") }
    var backupDialog by remember { mutableStateOf<String?>(null) }
    var backupPass by remember { mutableStateOf("") }

    MaterialTheme {
        Scaffold { padding ->
            Column(
                Modifier.padding(padding).padding(20.dp).fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("ZYNORA", style = MaterialTheme.typography.headlineLarge)
                Text("YOUR PERSONAL AI ASSISTANT", style = MaterialTheme.typography.labelMedium)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("তোমার সহকারী প্রস্তুত", style = MaterialTheme.typography.titleMedium)
                        Text(status)
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Owner & Family Directory", style = MaterialTheme.typography.titleMedium)
                        Text("Owner: আবু বকর ইমন")
                        Text("স্ত্রী: সোনালী শেখ")
                        Text("মেয়ে: ইনিয়া শেখ আজমিরী")
                        Text("বাবা: মরহুম রহিম শেখ")
                        Text("মা: ফারজানা বেগম আলো")
                        Text("ছোট ভাই: জোনায়েদ শেখ")
                        Text("ছোট মা: শিমু বেগম — বাড়ি: শান্তিনগর")
                        Text("খালাতো বোন: সাদিয়া জান্নাত মিম, ইয়াসফা নূর")
                        Text("মামাতো বোন: আদিতা")
                        Text("নিজের ঠিকানা: গোয়ালগুননী, রিকাবী বাজার, মুন্সিগঞ্জ সদর, মুন্সিগঞ্জ — ১৫০১")
                        Text("নানিবাড়ি: বাসতলা — মরহুম জান শরীফ মোল্লার বাসা")
                        Text("শ্বশুরবাড়ি: কালিন্দিপাড়া")
                        Text("নাম বা ঠিকানা জানতে লিখে/বলে জিজ্ঞেস করো। উত্তর বাংলা কণ্ঠেও শোনাবে।", style = MaterialTheme.typography.bodySmall)
                    }
                }

                OutlinedTextField(
                    value = command, onValueChange = { command = it },
                    label = { Text("কী করতে বলবে?") },
                    placeholder = { Text("যেমন: Settings খোলো / ফাইল ডিলিট করো") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        onCommand(command, minutes.toIntOrNull() ?: 5, reminder)
                        status = "তোমার নির্দেশ অনুযায়ী কাজ শুরু করেছি।"
                    }, modifier = Modifier.weight(1f)) { Text("নির্দেশ চালাও") }
                    OutlinedButton(onClick = onListen) { Text("🎙 ভয়েস কমান্ড") }
                }

                OutlinedButton(onClick = { backupDialog = "export"; backupPass = "" }, modifier = Modifier.fillMaxWidth()) { Text("🔐 Family Profile Backup Export") }
                OutlinedButton(onClick = { backupDialog = "import"; backupPass = "" }, modifier = Modifier.fillMaxWidth()) { Text("📂 অন্য ফোন থেকে Profile Backup Import") }
                Text("Backup AES-GCM encryption দিয়ে সুরক্ষিত। Export ও Import—দুই ফোনে একই password দিতে হবে। Password হারালে backup খোলা যাবে না।")
                if (backupDialog != null) {
                    AlertDialog(
                        onDismissRequest = { backupDialog = null },
                        title = { Text(if (backupDialog == "export") "Backup password তৈরি করো" else "Backup password দাও") },
                        text = { Column {
                            Text(if (backupDialog == "export") "কমপক্ষে ৮ অক্ষরের password দাও। অন্য ফোনে import করার সময় একই password লাগবে।" else "যে password দিয়ে backup export করেছিলে সেটি দাও।")
                            OutlinedTextField(value = backupPass, onValueChange = { backupPass = it }, label = { Text("Backup password") }, modifier = Modifier.fillMaxWidth())
                        } },
                        confirmButton = { TextButton(onClick = {
                            val mode = backupDialog
                            if (backupPass.length >= 8) {
                                if (mode == "export") onExportProfile(backupPass) else onImportProfile(backupPass)
                                backupDialog = null
                            }
                        }) { Text(if (backupDialog == "export") "Export" else "Import") } },
                        dismissButton = { TextButton(onClick = { backupDialog = null }) { Text("বাতিল") } }
                    )
                }
                HorizontalDivider()
                Text("দ্রুত কাজ", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = {
                    onOpenSettings()
                    status = "তোমার নির্দেশে Settings খোলা হচ্ছে।"
                }, modifier = Modifier.fillMaxWidth()) { Text("ফোনের Settings খোলো") }

                OutlinedTextField(
                    value = minutes,
                    onValueChange = { minutes = it.filter(Char::isDigit).take(5) },
                    label = { Text("কত মিনিট পরে? (১–১০০৮০)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reminder, onValueChange = { reminder = it },
                    label = { Text("রিমাইন্ডারের বার্তা") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = {
                    onReminder(minutes.toIntOrNull() ?: 5, reminder)
                    status = "তোমার নির্দেশে রিমাইন্ডার সেট করা হয়েছে।"
                }, modifier = Modifier.fillMaxWidth()) { Text("রিমাইন্ডার সেট করো") }

                OutlinedButton(onClick = {
                    onDeleteFile()
                    status = "ডিলিটের জন্য ফাইল নির্বাচন করো। নির্বাচিত ফাইলেই কাজ হবে।"
                }, modifier = Modifier.fillMaxWidth()) { Text("নির্দেশ অনুযায়ী ফাইল ডিলিট") }
                OutlinedButton(onClick = {
                    onShareFile()
                    status = "শেয়ার করার ফাইল নির্বাচন করো। এরপর Android-এর শেয়ার অপশন খুলবে।"
                }, modifier = Modifier.fillMaxWidth()) { Text("ফাইল শেয়ার / পাঠাও") }

                Text(
                    "নোট: ফাইল পাঠানোর ক্ষেত্রে Android শেয়ার শিটে গন্তব্য অ্যাপ/প্রাপক নিজে নির্বাচন করতে হবে। ZYNORA নিজে থেকে কোনো নম্বরে পাঠানোর দাবি করছে না।",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "নিরাপত্তা: ZYNORA শুধু তোমার দেওয়া নির্দেশে কাজ শুরু করে। অচেনা নির্দেশে কাজ করে না; অস্পষ্ট হলে ব্যাখ্যা চাইবে।",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

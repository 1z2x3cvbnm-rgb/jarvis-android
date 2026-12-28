package com.example.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.util.Locale

data class ChatLine(val from: String, val text: String)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var onRecognized: ((String) -> Unit)? = null

    private val micPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListeningInternal()
    }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Notification permission is optional for basic app use. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        }
        setContent { JarvisScreen(
            speak = { speak(it) },
            listen = { callback ->
                onRecognized = callback
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) startListeningInternal()
                else micPermission.launch(Manifest.permission.RECORD_AUDIO)
            },
            stopListening = { speechRecognizer?.cancel() },
            startBackground = { startBackgroundWakeService() },
            stopBackground = { stopService(Intent(this, JarvisWakeService::class.java)) },
            runCommand = { command -> executeCommand(command) }
        ) }
    }

    private fun startBackgroundWakeService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        try {
            ContextCompat.startForegroundService(this, Intent(this, JarvisWakeService::class.java))
        } catch (_: Exception) {
            // Android can reject microphone foreground-service startup if its policy
            // preconditions are not met; user can retry while the activity is visible.
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("ru", "RU")
            // Android voices vary by device. Prefer a voice whose name suggests male,
            // if the installed TTS engine exposes one; otherwise use its default Russian voice.
            val candidate = tts?.voices?.firstOrNull {
                it.locale.language == "ru" &&
                (it.name.contains("male", true) || it.name.contains("man", true))
            }
            if (candidate != null) tts?.voice = candidate
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
    }

    private fun startListeningInternal() {
        val recognizer = speechRecognizer ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { onRecognized?.invoke("") }
            override fun onResults(results: Bundle?) {
                val result = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                onRecognized?.invoke(result)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer.startListening(intent)
    }

    private fun executeCommand(raw: String): String? {
        val command = raw.lowercase(Locale.getDefault())
        val packageName = when {
            "youtube" in command || "ютуб" in command -> "com.google.android.youtube"
            "карты" in command || "maps" in command -> "com.google.android.apps.maps"
            "настройки" in command -> "com.android.settings"
            "камера" in command -> "com.android.camera2"
            else -> null
        }
        if (packageName != null) {
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) {
                startActivity(launch)
                return "Открываю приложение."
            }
            return "Не удалось найти это приложение на устройстве."
        }
        if ("открой браузер" in command || "открой интернет" in command) {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com")))
            return "Открываю браузер."
        }
        return null
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisScreen(
    speak: (String) -> Unit,
    listen: ((String) -> Unit) -> Unit,
    stopListening: () -> Unit,
    startBackground: () -> Unit,
    stopBackground: () -> Unit,
    runCommand: (String) -> String?
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("jarvis_memory", 0) }
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var voiceMode by remember { mutableStateOf(false) }
    var backgroundMode by remember { mutableStateOf(false) }
    var wakeWordHeard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf(ChatLine("JARVIS", "Здравствуйте. Я Джарвис. Чем могу помочь?")) }

    fun beginJarvisListening() {
        listening = true
        listen { recognized ->
            val phrase = recognized.trim()
            if (phrase.isNotBlank() && voiceMode) {
                val lower = phrase.lowercase()
                if (lower.contains("стоп прослушивание") || lower.contains("выключись джарвис")) {
                    voiceMode = false
                    wakeWordHeard = false
                    listening = false
                    val reply = "Режим голосовой активации выключен."
                    lines.add(ChatLine("JARVIS", reply))
                    speak(reply)
                    return@listen
                }
                if (!wakeWordHeard) {
                    val wakeIndex = lower.indexOf("джарвис")
                    if (wakeIndex >= 0) {
                        wakeWordHeard = true
                        val command = (phrase.substring(0, wakeIndex) + phrase.substring(wakeIndex + "джарвис".length)).trim()
                        if (command.isNotBlank()) addUser(command)
                        else {
                            val reply = "Слушаю вас."
                            lines.add(ChatLine("JARVIS", reply))
                            speak(reply)
                        }
                    }
                } else {
                    addUser(phrase)
                }
            } else if (!voiceMode && phrase.isNotBlank()) {
                addUser(phrase)
            }
            scope.launch {
                delay(900)
                if (voiceMode) beginJarvisListening() else listening = false
            }
        }
    }

    fun addUser(text: String) {
        if (text.isBlank()) return
        lines.add(ChatLine("Вы", text))
        input = ""
        val commandAnswer = runCommand(text)
        if (commandAnswer != null) {
            lines.add(ChatLine("JARVIS", commandAnswer))
            speak(commandAnswer)
            return
        }
        val rememberPrefix = listOf("запомни ", "запомни: ", "remember ")
            .firstOrNull { text.lowercase().startsWith(it) }
        if (rememberPrefix != null) {
            val memory = text.drop(rememberPrefix.length).trim()
            prefs.edit().putString("user_note", memory).apply()
            val answer = "Запомнил: $memory"
            lines.add(ChatLine("JARVIS", answer))
            speak(answer)
            return
        }
        if (text.lowercase().contains("что ты помнишь") || text.lowercase().contains("что ты запомнил")) {
            val memory = prefs.getString("user_note", null)
            val answer = memory?.let { "Я помню: $it" } ?: "Пока у меня нет сохранённых заметок."
            lines.add(ChatLine("JARVIS", answer))
            speak(answer)
            return
        }
        scope.launch {
            busy = true
            try {
                val answer = if (text.lowercase().startsWith("найди ") ||
                    text.lowercase().startsWith("поищи ") ||
                    text.lowercase().startsWith("поиск ")) {
                    JarvisApi.search(text.substringAfter(" ").trim())
                } else {
                    JarvisApi.chat(text, prefs.getString("user_note", null))
                }
                lines.add(ChatLine("JARVIS", answer))
                speak(answer)
            } catch (e: Exception) {
                val message = "Не удалось связаться с сервером. Проверь подключение и адрес сервера."
                lines.add(ChatLine("JARVIS", message))
                speak(message)
            } finally { busy = false }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF55C7FF),
        background = Color(0xFF07111F),
        surface = Color(0xFF101F32)
    )) {
        Scaffold(containerColor = Color(0xFF07111F)) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                Text("J.A.R.V.I.S.", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF71D5FF))
                Text("Персональный голосовой помощник", color = Color.LightGray)
                Spacer(Modifier.height(10.dp))
                val pulse = rememberInfiniteTransition(label = "jarvisPulse")
                val glow by pulse.animateFloat(
                    initialValue = 0.72f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "glow"
                )
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(104.dp * glow).background(
                            Color(0xFF0D4770).copy(alpha = if (voiceMode) 0.55f else 0.28f),
                            CircleShape
                        ).border(1.dp, Color(0xFF54CFFF).copy(alpha = glow), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("J", color = Color(0xFF9BE7FF), style = MaterialTheme.typography.headlineLarge)
                    }
                }
                Text(
                    if (voiceMode && !wakeWordHeard) "Скажи «Джарвис», чтобы активировать" else if (voiceMode) "Джарвис слушает команду" else "Голосовой режим выключен",
                    color = if (voiceMode) Color(0xFF71D5FF) else Color.LightGray,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(lines) { line ->
                        val isJarvis = line.from == "JARVIS"
                        Column(
                            Modifier.fillMaxWidth().background(
                                if (isJarvis) Color(0xFF10263B) else Color(0xFF1A3448),
                                RoundedCornerShape(14.dp)
                            ).padding(12.dp)
                        ) {
                            Text(line.from, color = Color(0xFF71D5FF), style = MaterialTheme.typography.labelMedium)
                            Text(line.text, color = Color.White)
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Скажи или напиши команду…") },
                        maxLines = 3
                    )
                    IconButton(onClick = { addUser(input) }, enabled = input.isNotBlank()) {
                        Icon(Icons.Default.Send, contentDescription = "Отправить", tint = Color(0xFF71D5FF))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (backgroundMode) {
                            stopBackground()
                            backgroundMode = false
                        } else {
                            startBackground()
                            backgroundMode = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text(if (backgroundMode) "ОСТАНОВИТЬ ФОНОВЫЙ РЕЖИМ" else "ВКЛЮЧИТЬ ФОНОВЫЙ РЕЖИМ")
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (voiceMode) {
                            voiceMode = false
                            wakeWordHeard = false
                            listening = false
                            stopListening()
                        } else {
                            voiceMode = true
                            wakeWordHeard = false
                            beginJarvisListening()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (voiceMode) "ВЫКЛЮЧИТЬ ГОЛОСОВОЙ РЕЖИМ" else "АКТИВИРОВАТЬ ДЖАРВИСА")
                }
            }
        }
    }
}

object JarvisApi {
    suspend fun chat(message: String, memory: String?): String = withContext(Dispatchers.IO) {
        post("/chat", org.json.JSONObject().put("message", message).put("memory", memory ?: ""))
    }

    suspend fun search(query: String): String = withContext(Dispatchers.IO) {
        val result = org.json.JSONObject(post("/search", org.json.JSONObject().put("query", query)))
        val items = result.optJSONArray("results") ?: org.json.JSONArray()
        if (items.length() == 0) "Ничего не найдено." else buildString {
            for (i in 0 until minOf(items.length(), 5)) {
                val item = items.getJSONObject(i)
                append("• ").append(item.optString("title")).append("\n")
                append(item.optString("content")).append("\n")
                append(item.optString("url")).append("\n\n")
            }
        }
    }

    private fun post(path: String, body: org.json.JSONObject): String {
        val url = java.net.URL("${BuildConfig.BASE_URL}$path")
        val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        val responseCode = connection.responseCode
        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        connection.disconnect()
        if (responseCode !in 200..299) throw IllegalStateException(response)
        return if (path == "/chat") org.json.JSONObject(response).optString("answer", "Не получил ответ.")
        else response
    }
}

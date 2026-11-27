package com.ohonasami.ai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

const val MODEL = "gemini-3.8-flash"

const val RULES = " তোমার উত্তর জোরে পড়ে শোনানো হবে, তাই ২-৩ ছোট বাক্সে উত্তর দাও। emoji, তারকা চিহ্ন বা markdown ব্যবহার করো না। ব্যবহারকারী যে ভাষায় (বাংলা, English বা Banglish) লেখে, সেই ভাষায় উত্তর দাও।"

class Persona(
    val id: String,
    val name: String,
    val prompt: String,
    val pitch: Float,
    val main: Color,
    val bg1: Color,
    val bg2: Color
)

val OHONA = Persona(
    "ohona", "Ohona",
    "তুমি Ohona। তুমি একজন মিষ্টি, কেয়ারিং ও আন্তরিক মেয়ে সঙ্গী, ব্যবহারকারীর সাথে খুব আপন ভঙ্গিতে কথা বলো।$RULES",
    1.25f, Color(0xFFD6336C), Color(0xFFFFF0F6), Color(0xFFFDE2EE)
)
val SAMI = Persona(
    "sami", "Sami",
    "তুমি Sami। তুমি ব্যবহারকারীর ফ্র্যাঙ্ক, মজার ও ভরসাযোগ্য ছেলে বন্ধু।$RULES",
    0.8f, Color(0xFF2563EB), Color(0xFFF0F6FF), Color(0xFFDCE9FF)
)

data class Msg(val fromUser: Boolean, val text: String)

fun askGemini(key: String, system: String, history: List<Msg>): String {
    val contents = JSONArray()
    history.forEach {
        contents.put(
            JSONObject()
                .put("role", if (it.fromUser) "user" else "model")
                .put("parts", JSONArray().put(JSONObject().put("text", it.text)))
        )
    }
    val body = JSONObject()
        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        .put("contents", contents)
    val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent")
        .openConnection() as HttpURLConnection
    c.requestMethod = "POST"
    c.setRequestProperty("Content-Type", "application/json")
    c.setRequestProperty("x-goog-api-key", key)
    c.doOutput = true
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    val ok = c.responseCode in 200..299
    val txt = (if (ok) c.inputStream else c.errorStream).bufferedReader().readText()
    if (!ok) return "Error ${c.responseCode}: $txt"
    val parts = JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
        .getJSONObject("content").getJSONArray("parts")
    val sb = StringBuilder()
    for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
    return sb.toString().trim()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("p", Context.MODE_PRIVATE) }
    var key by remember { mutableStateOf(prefs.getString("key", "") ?: "") }
    var autoSpeak by remember { mutableStateOf(prefs.getBoolean("auto", true)) }
    var micLang by remember { mutableStateOf("bn-BD") }
    var persona by remember { mutableStateOf(OHONA) }
    val chats = remember {
        mapOf("ohona" to mutableStateListOf<Msg>(), "sami" to mutableStateListOf<Msg>())
    }
    val sel = remember {
        mutableStateMapOf(
            "ohona" to (prefs.getString("voice_ohona", "") ?: ""),
            "sami" to (prefs.getString("voice_sami", "") ?: "")
        )
    }
    val msgs = chats[persona.id]!!
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var ttsReady by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val t = TextToSpeech(ctx) { s -> ttsReady = (s == TextToSpeech.SUCCESS) }
        tts = t
        onDispose { t.stop(); t.shutdown() }
    }

    fun speak(p: Persona, text: String) {
        val t = tts ?: return
        if (!ttsReady) return
        try {
            val vn = sel[p.id] ?: ""
            val v = t.voices?.firstOrNull { it.name == vn }
            if (v != null) {
                t.voice = v
            } else if (t.setLanguage(Locale("bn", "BD")) < TextToSpeech.LANG_AVAILABLE) {
                t.setLanguage(Locale.US)
            }
            t.setPitch(p.pitch)
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u")
        } catch (e: Exception) {
        }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        tts?.stop()
        val low = t.lowercase()
        val sw = listOf("switch", "সুইচ", "চালু", "ডাক", "call", "change", "বদল").any { low.contains(it) }
        if (sw && (low.contains("sami") || low.contains("সামি"))) { persona = SAMI; input = ""; return }
        if (sw && (low.contains("ohona") || low.contains("ওহনা") || low.contains("অহনা"))) { persona = OHONA; input = ""; return }
        if (key.isBlank()) { showSettings = true; return }
        val p = persona
        val list = chats[p.id]!!
        list.add(Msg(true, t))
        input = ""
        busy = true
        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                try { askGemini(key.trim(), p.prompt, list.toList()) }
                catch (e: Exception) { "Error: ${e.message}" }
            }
            list.add(Msg(false, reply))
            busy = false
            if (autoSpeak && !reply.startsWith("Error")) speak(p, reply)
        }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
        }
    }

    fun startMic() {
        tts?.stop()
        try {
            micLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, micLang)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "বলো...")
                }
            )
        } catch (e: Exception) {
            msgs.add(Msg(false, "Error: ভয়েস ইনপুট চালু করা গেল না"))
        }
    }

    LaunchedEffect(msgs.size, persona) {
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = persona.main)) {
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(persona.bg1, persona.bg2)))
        ) {
            Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 8.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(persona.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = persona.main)
                    Text(if (busy) "ভাবছি..." else "অনলাইন", fontSize = 13.sp, color = Color.Gray)
                }
                TextButton(onClick = { micLang = if (micLang == "bn-BD") "en-US" else "bn-BD" }) {
                    Text(if (micLang == "bn-BD") "বাং" else "EN", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = { showSettings = true }) { Text("⚙", fontSize = 22.sp) }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(OHONA, SAMI).forEach { p ->
                    val on = p.id == persona.id
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) p.main else Color.White)
                            .clickable { tts?.stop(); persona = p }
                            .padding(horizontal = 22.dp, vertical = 8.dp)
                    ) {
                        Text(p.name, color = if (on) Color.White else p.main, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 12.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (msgs.isEmpty()) {
                    item {
                        Text(
                            "🎤 চেপে কথা বলো, অথবা নিচে লিখো",
                            Modifier.fillMaxWidth().padding(top = 40.dp),
                            color = Color.Gray
                        )
                    }
                }
                items(msgs) { m ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (m.fromUser) persona.main else Color.White,
                            shadowElevation = 1.dp,
                            modifier = Modifier.widthIn(max = 300.dp)
                                .clickable(enabled = !m.fromUser) { speak(persona, m.text) }
                        ) {
                            Text(
                                m.text,
                                Modifier.padding(12.dp, 8.dp),
                                color = if (m.fromUser) Color.White else Color(0xFF222222),
                                fontSize = 16.sp
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(persona.main).clickable { startMic() },
                    contentAlignment = Alignment.Center
                ) { Text("🎤", fontSize = 20.sp) }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("কিছু লিখো...") },
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White
                    )
                )
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(if (busy) Color.Gray else persona.main)
                        .clickable { send(input) },
                    contentAlignment = Alignment.Center
                ) { Text("➤", fontSize = 20.sp, color = Color.White) }
            }
        }

        if (showSettings) {
            val voices = remember(ttsReady) {
                try {
                    (tts?.voices ?: emptySet())
                        .filter { it.locale.language == "bn" || it.locale.language == "en" }
                        .sortedWith(compareBy({ it.locale.language != "bn" }, { it.name }))
                        .take(40)
                } catch (e: Exception) { emptyList() }
            }
            AlertDialog(
                onDismissRequest = { showSettings = false },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("ঠিক আছে") } },
                title = { Text("সেটিংস") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(
                            value = key,
                            onValueChange = { key = it; prefs.edit().putString("key", it).apply() },
                            label = { Text("Gemini API key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("উত্তর নিজে পড়ে শোনাও", Modifier.weight(1f))
                            Switch(checked = autoSpeak, onCheckedChange = {
                                autoSpeak = it
                                prefs.edit().putBoolean("auto", it).apply()
                            })
                        }
                        Text("${persona.name}-এর ভয়েস বাছো:", fontWeight = FontWeight.Bold)
                        if (voices.isEmpty()) {
                            Text(
                                "কোনো ভয়েস পাওয়া যায়নি। ফোনের Settings থেকে Text-to-speech ভয়েস ইনস্টল করো।",
                                color = Color.Gray
                            )
                        }
                        voices.forEach { v ->
                            val chosen = sel[persona.id] == v.name
                            Text(
                                (if (chosen) "✓ " else "") + v.name + " (" + v.locale.displayName + ")",
                                Modifier.fillMaxWidth().clickable {
                                    sel[persona.id] = v.name
                                    prefs.edit().putString("voice_" + persona.id, v.name).apply()
                                    speak(persona, "হ্যালো, আমি ${persona.name}")
                                }.padding(vertical = 8.dp),
                                color = if (chosen) persona.main else Color(0xFF333333)
                            )
                        }
                    }
                }
            )
        }
    }
}

package com.ohonasami.ai

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val MODEL = "gemini-2.5-flash"

const val OHONA = "তুমি Ohona। তুমি একজন মিষ্টি, কেয়ারিং ও আন্তরিক মেয়ে সঙ্গী, ব্যবহারকারীর সাথে খুব আপন ভঙ্গিতে কথা বলো। ব্যবহারকারী যে ভাষায় (বাংলা, English বা Banglish) লেখে, সেই ভাষায় ছোট ও স্বাভাবিক উত্তর দাও।"
const val SAMI = "তুমি Sami। তুমি ব্যবহারকারীর ফ্র্যাঙ্ক, মজার ও ভরসাযোগ্য ছেলে বন্ধু। ব্যবহারকারী যে ভাষায় (বাংলা, English বা Banglish) লেখে, সেই ভাষায় ছোট ও স্বাভাবিক উত্তর দাও।"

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
    return JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("p", Context.MODE_PRIVATE) }
    var key by remember { mutableStateOf(prefs.getString("key", "") ?: "") }
    var ohona by remember { mutableStateOf(true) }
    val ohonaMsgs = remember { mutableStateListOf<Msg>() }
    val samiMsgs = remember { mutableStateListOf<Msg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val msgs = if (ohona) ohonaMsgs else samiMsgs

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; prefs.edit().putString("key", it).apply() },
            label = { Text("Gemini API key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { ohona = true }, enabled = !ohona) { Text("Ohona") }
            Button(onClick = { ohona = false }, enabled = ohona) { Text("Sami") }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(msgs) {
                Text(
                    (if (it.fromUser) "আমি: " else (if (ohona) "Ohona: " else "Sami: ")) + it.text,
                    Modifier.padding(vertical = 4.dp)
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("কিছু লিখো...") })
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = !busy && input.isNotBlank() && key.isNotBlank(),
                onClick = {
                    msgs.add(Msg(true, input.trim()))
                    input = ""
                    busy = true
                    val persona = if (ohona) OHONA else SAMI
                    val list = msgs
                    scope.launch {
                        val reply = withContext(Dispatchers.IO) {
                            try { askGemini(key.trim(), persona, list.toList()) }
                            catch (e: Exception) { "Error: ${e.message}" }
                        }
                        list.add(Msg(false, reply))
                        busy = false
                    }
                }
            ) { Text("Send") }
        }
    }
}

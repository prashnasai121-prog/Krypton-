package app.krypton
import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.util.Locale

class MainActivity : ComponentActivity() {
  private lateinit var tts: TextToSpeech
  private var rec: SpeechRecognizer? = null
  private var listening by mutableStateOf(false)
  private var tamil by mutableStateOf(false)
  private var visible = false

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val prefs = getSharedPreferences("k", MODE_PRIVATE)
    Agent.url = prefs.getString("url", "")!!; Agent.token = prefs.getString("token", "")!!
    Agent.memory = prefs.getString("memory", "")!!
    Agent.saveMemory = { prefs.edit().putString("memory", it).apply() }
    tts = TextToSpeech(applicationContext) {}
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String?) {}
      override fun onDone(id: String?) = runOnUiThread { listen() }
      @Deprecated("") override fun onError(id: String?) {}
    })
    Agent.speak = {
      rec?.cancel()
      tts.language = if (it.any { ch -> ch in '\u0B80'..'\u0BFF' }) Locale("ta", "IN") else Locale("en", "IN")
      tts.speak(it, TextToSpeech.QUEUE_FLUSH, null, "r")
    }
    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    setContent {
      MaterialTheme(darkColorScheme(primary = Color.Cyan, background = Color.Black)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
          var url by remember { mutableStateOf(Agent.url) }
          var token by remember { mutableStateOf(Agent.token) }
          var text by remember { mutableStateOf("") }
          val angle by rememberInfiniteTransition(label = "a").animateFloat(0f, 360f,
            infiniteRepeatable(tween(if (Agent.state == "Ready") 6000 else 1200, easing = LinearEasing)), label = "r")
          Column(Modifier.safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("KRYPTON · ${Agent.state}", color = Color.Cyan)
            Canvas(Modifier.size(120.dp).padding(8.dp)) {
              for (i in 0..2) drawArc(Color.Cyan, angle * (i + 1), 260f - i * 50, false, style = Stroke(6f),
                topLeft = center * (i * 0.2f), size = size * (1 - i * 0.2f))
            }
            Row {
              Button({ listening = !listening; if (listening) listen() else rec?.cancel() }) { Text(if (listening) "Stop mic" else "Hey Krypton") }
              TextButton({ tamil = !tamil; rec?.cancel(); listen() }) { Text(if (tamil) "தமிழ்" else "English") }
              TextButton({ Agent.stop(); tts.stop() }) { Text("Stop") }
            }
            Row {
              TextButton({ startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Enable control") }
              TextButton({ Agent.clear() }) { Text("Clear memory") }
            }
            OutlinedTextField(url, { url = it; Agent.url = it; prefs.edit().putString("url", it).apply() }, label = { Text("Server https URL") }, singleLine = true)
            OutlinedTextField(token, { token = it; Agent.token = it; prefs.edit().putString("token", it).apply() }, label = { Text("Server token") }, singleLine = true)
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(Agent.log.reversed()) { Text(it, Modifier.padding(6.dp)) } }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Command") },
              trailingIcon = { TextButton({ Agent.ask(text); text = "" }) { Text("Send") } })
          }
        }
      }
    }
  }
  private fun listen() {
    if (!listening || !visible) return
    rec?.destroy()
    rec = SpeechRecognizer.createSpeechRecognizer(this).apply {
      setRecognitionListener(object : RecognitionListener {
        override fun onResults(r: Bundle) {
          val said = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
          val wake = Regex("(hey|ஹே)\\s*(krypton|crypton|கிரிப்டான்)", RegexOption.IGNORE_CASE).find(said)
          val command = wake?.let { said.substring(it.range.last + 1).trim() }.orEmpty()
          if (command.isNotEmpty()) Agent.ask(command)
          window.decorView.postDelayed({ if (!tts.isSpeaking) listen() }, 400)
        }
        override fun onError(e: Int) { window.decorView.postDelayed({ if (!tts.isSpeaking) listen() }, 1000) }
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(p: Bundle?) {}
        override fun onEvent(t: Int, p: Bundle?) {}
      })
      startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (tamil) "ta-IN" else "en-IN"))
    }
  }
  override fun onStart() { super.onStart(); visible = true; listen() }
  override fun onStop() { visible = false; rec?.cancel(); super.onStop() }
  override fun onDestroy() { rec?.destroy(); tts.shutdown(); super.onDestroy() }
}

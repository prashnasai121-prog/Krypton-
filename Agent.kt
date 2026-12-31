package app.krypton
import androidx.compose.runtime.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import org.json.*

object Agent {
  val log = mutableStateListOf<String>()
  var state by mutableStateOf("Ready")
  var url = ""; var token = ""; var memory = ""
  var saveMemory: (String) -> Unit = {}
  var speak: (String) -> Unit = {}
  private val scope = MainScope()
  private var job: Job? = null
  private var history = JSONArray()
  private val risky = Regex("send|pay|buy|order|delete|remove|confirm|install|post|call|அனுப்பு|நீக்கு", RegexOption.IGNORE_CASE)

  fun stop() { job?.cancel(); state = "Ready" }
  fun clear() { stop(); log.clear(); history = JSONArray(); memory = ""; saveMemory("") }

  fun ask(text: String) {
    if (job?.isActive == true || text.isBlank()) return
    log.add("You: $text")
    job = scope.launch {
      val reply = try { run(text) } catch (e: CancellationException) { throw e } catch (e: Exception) { "Error: ${e.message}" }
      log.add("Krypton: $reply"); state = "Ready"; speak(reply)
    }
  }
  private suspend fun post(messages: JSONArray): JSONObject = withContext(Dispatchers.IO) {
    val c = URL(url.trimEnd('/') + "/chat").openConnection() as HttpsURLConnection
    c.requestMethod = "POST"; c.doOutput = true; c.readTimeout = 120000
    c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("X-Token", token)
    c.outputStream.use { it.write(JSONObject().put("messages", messages).put("memory", memory).toString().toByteArray()) }
    check(c.responseCode == 200) { "server returned ${c.responseCode}" }
    JSONObject(c.inputStream.bufferedReader().readText())
  }
  private suspend fun run(text: String): String {
    val msgs = JSONArray(history.toString()).put(JSONObject().put("role", "user").put("content", text))
    var allowed = false
    repeat(20) {
      state = "Thinking"
      val r = post(msgs)
      val content = r.getJSONArray("content")
      msgs.put(JSONObject().put("role", "assistant").put("content", content))
      if (r.getString("stop_reason") == "pause_turn") return@repeat
      val blocks = (0 until content.length()).map { content.getJSONObject(it) }
      val calls = blocks.filter { it.getString("type") == "tool_use" }
      if (calls.isEmpty()) {
        val reply = blocks.filter { it.getString("type") == "text" }.joinToString("") { it.getString("text") }
        history.put(JSONObject().put("role", "user").put("content", text))
        history.put(JSONObject().put("role", "assistant").put("content", reply.ifEmpty { "Done." }))
        while (history.length() > 12) history.remove(0)
        return reply.ifEmpty { "I couldn't finish that." }
      }
      val results = JSONArray()
      for (call in calls) {
        val name = call.getString("name"); val a = call.getJSONObject("input")
        val res = JSONObject().put("type", "tool_result").put("tool_use_id", call.getString("id"))
        val phone = Control.me
        val out: Any = if (name == "remember") {
          memory += a.getString("text") + "\n"; saveMemory(memory); "saved"
        } else if (phone == null) "Accessibility service is off. Ask the owner to enable it."
        else {
          if (!allowed) allowed = phone.ask("Let Krypton see and control the screen for: $text")
          val danger = (name == "tap" && risky.containsMatchIn(phone.label(a.getInt("id")))) || (name == "type" && a.getBoolean("enter"))
          if (!allowed || (danger && !phone.ask("Confirm: $name ${if (name == "tap") phone.label(a.getInt("id")) else a.getString("text")}"))) "Owner refused."
          else {
            state = name
            val ok = when (name) {
              "read_screen" -> null
              "screenshot" -> null
              "tap" -> phone.tap(a.getInt("id"))
              "type" -> phone.type(a.getInt("id"), a.getString("text"), a.getBoolean("enter"))
              "scroll" -> phone.scroll(a.getInt("id"), a.getBoolean("down"))
              "open_app" -> phone.open(a.getString("name"))
              "back" -> phone.performGlobalAction(1)
              "home" -> phone.performGlobalAction(2)
              else -> false
            }
            delay(1500)
            if (name == "screenshot") phone.shot()?.let { img -> JSONArray().put(JSONObject().put("type", "image")
              .put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", img))) } ?: "screenshot failed"
            else "success=${ok ?: true}\nScreen now:\n${phone.read()}"
          }
        }
        results.put(res.put("content", out))
      }
      msgs.put(JSONObject().put("role", "user").put("content", results))
    }
    return "I stopped after 20 steps."
  }
}

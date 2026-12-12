package ru.voiceadmin

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.squareup.okhttp3.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.IOException
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val requestShizuku = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { VoiceAdminUI() } }

    @Composable private fun VoiceAdminUI() {
        val prefs = remember {
            val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(this, "secure_settings", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }
        var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
        var prompt by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("claude-sonnet-4-6") }
        var answer by remember { mutableStateOf("") }
        var commandText by remember { mutableStateOf("") }
        var output by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var showDangerConfirm by remember { mutableStateOf(false) }
        var dangerous by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) prompt = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        }
        val client = remember { OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build() }
        fun isDanger(cmd: String) = Regex("(?i)(\\brm\\b|pm\\s+uninstall|wipe|format|reboot|settings\\s+put\\s+global|\\bdd\\b)").containsMatchIn(cmd)
        suspend fun askClaude(userText: String, feedback: String = ""): JSONObject = withContext(Dispatchers.IO) {
            val body = JSONObject().put("model", model).put("max_tokens", 1200).put("system",
                "Ты Android-администратор. Предлагай только команды shell, применимые через Shizuku без root. Не выдумывай возможности. Возвращай строго JSON: explanation (string), commands (array строк), dangerous (boolean). Команды должны быть понятны и обратимы, если возможно.")
                .put("messages", JSONArray().put(JSONObject().put("role","user").put("content", userText + if(feedback.isNotBlank()) "\nРезультат выполнения: $feedback" else "")))
            val req = Request.Builder().url("https://api.anthropic.com/v1/messages")
                .addHeader("x-api-key", apiKey).addHeader("anthropic-version","2023-06-01")
                .addHeader("content-type","application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Anthropic HTTP ${response.code}: ${response.body?.string()}")
                val text = JSONObject(response.body!!.string()).getJSONArray("content").getJSONObject(0).getString("text")
                JSONObject(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
            }
        }
        MaterialTheme {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Voice Admin", style = MaterialTheme.typography.headlineMedium)
                Text("Команды Android через Shizuku • без root")
                OutlinedTextField(apiKey, { apiKey = it; prefs.edit().putString("api_key", it).apply() }, label={Text("Anthropic API key")}, modifier=Modifier.fillMaxWidth())
                OutlinedTextField(model, { model=it }, label={Text("Модель Claude")}, modifier=Modifier.fillMaxWidth())
                OutlinedTextField(prompt, { prompt=it }, label={Text("Что сделать на телефоне?")}, modifier=Modifier.fillMaxWidth(), minLines=3)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={ speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) }) { Text("🎙 Голос") }
                    Button(enabled=!busy && apiKey.isNotBlank() && prompt.isNotBlank(), onClick={ busy=true; scope.launch { try { val j=askClaude(prompt); answer=j.optString("explanation"); commandText=j.optJSONArray("commands")?.let { a -> (0 until a.length()).joinToString("\n") { a.getString(it) } }.orEmpty(); dangerous=j.optBoolean("dangerous") || isDanger(commandText) } catch(e:Exception) { answer="Ошибка: ${e.message}" }; busy=false } }) { Text(if(busy) "Запрос…" else "Спросить Claude") }
                }
                if(answer.isNotBlank()) Text(answer)
                if(commandText.isNotBlank()) {
                    Text("Команды на проверку", style=MaterialTheme.typography.titleMedium)
                    OutlinedTextField(commandText, {commandText=it}, modifier=Modifier.fillMaxWidth(), minLines=3)
                    Text("Команды не выполняются автоматически. Проверьте каждую перед запуском.")
                    Button(onClick={ if(dangerous || isDanger(commandText)) showDangerConfirm=true else runCommands(commandText) { output = it } }) { Text("Показать подтверждение запуска") }
                }
                if(output.isNotBlank()) Text("Журнал:\n$output")
                if(showDangerConfirm) AlertDialog(onDismissRequest={showDangerConfirm=false}, title={Text("Опасные команды")}, text={Text("Команды могут удалить данные, изменить системные настройки или перезагрузить устройство. Выполняйте только если понимаете последствия.")}, confirmButton={ TextButton(onClick={showDangerConfirm=false; runCommands(commandText) { output = it }}) {Text("Всё равно продолжить")} }, dismissButton={TextButton(onClick={showDangerConfirm=false}){Text("Отмена")}})
            }
        }
    }
    private fun runCommands(commands: String, onResult: (String) -> Unit) {
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(1001)
                onResult("Запрошено разрешение Shizuku. После выдачи нажмите запуск ещё раз.")
                return
            }
            Thread {
                try {
                    val proc = Shizuku.newProcess(arrayOf("sh", "-c", commands), null, null)
                    val stdout = proc.inputStream.bufferedReader().readText()
                    val stderr = proc.errorStream.bufferedReader().readText()
                    val code = proc.waitFor()
                    runOnUiThread { onResult("Exit code: $code\\n$stdout\\n$stderr") }
                } catch (e: Exception) { runOnUiThread { onResult("Ошибка запуска: ${e.message}") } }
            }.start()
        } catch (e: Exception) { onResult("Shizuku недоступен: ${e.message}") }
    }
}

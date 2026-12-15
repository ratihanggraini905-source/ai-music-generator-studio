package com.musicstudio.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.MINUTES)
        .callTimeout(35, TimeUnit.MINUTES)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        setContent {
            StudioScreen(
                onCopyPrompt = { text ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ACE-Step music prompt", text))
                    Toast.makeText(this, "Prompt berhasil disalin. Tempel di halaman ACE-Step.", Toast.LENGTH_LONG).show()
                },
                onOpenFreeAI = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/spaces/ACE-Music/Ace-Step-v1.5"))
                    startActivity(intent)
                },
                onAudioSelected = { uri ->
                    player.setMediaItem(MediaItem.fromUri(uri))
                    player.prepare()
                },
                onPlay = { player.play() },
                onPause = { player.pause() },
                onGenerate = { uri, token, mode, genre, prompt, complete ->
                    lifecycleScope.launch {
                        var temp: File? = null
                        try {
                            complete(null, "Mengirim audio ke ACE-Step gratis…")
                            val resultFile = withContext(Dispatchers.IO) {
                                val base = "https://ace-music-ace-step-v1-5.hf.space"
                                val hfToken = token.trim()
                                require(hfToken.startsWith("hf_")) { "Masukkan Hugging Face token (hf_...). Token memakai kuota ZeroGPU akun Anda." }
                                val mime = contentResolver.getType(uri) ?: "audio/mpeg"
                                val ext = if (mime.contains("wav", true)) ".wav" else if (mime.contains("flac", true)) ".flac" else ".mp3"
                                temp = File(cacheDir, "source_${System.currentTimeMillis()}$ext")
                                contentResolver.openInputStream(uri)?.use { input -> temp!!.outputStream().use { input.copyTo(it) } } ?: error("Tidak dapat membaca audio.")
                                val cover = mode == "cover"
                                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                                    .addFormDataPart("caption", "$genre music. $prompt")
                                    .addFormDataPart("task_type", if (cover) "cover" else "text2music")
                                    .addFormDataPart("thinking", "true")
                                    .addFormDataPart("audio_format", "mp3")
                                    .addFormDataPart("batch_size", "1")
                                    .addFormDataPart("inference_steps", "8")
                                    .addFormDataPart("audio_cover_strength", "0.8")
                                    .addFormDataPart(if (cover) "src_audio" else "reference_audio", temp!!.name, temp!!.asRequestBody(mime.toMediaType()))
                                    .build()
                                fun req(url: String) = Request.Builder().url(url).header("X-HF-Authorization", "Bearer $hfToken").header("Accept", "application/json")
                                val jobId = http.newCall(req("$base/v1/music/generate").post(body).build()).execute().use { r ->
                                    val raw = r.body?.string().orEmpty()
                                    if (!r.isSuccessful) {
                                        if (r.code == 405 || r.code == 404) {
                                            val apiInfo = runCatching {
                                                http.newCall(req("$base/gradio_api/info").get().build()).execute().use { info ->
                                                    val rawInfo = info.body?.string().orEmpty()
                                                    if (!info.isSuccessful) {
                                                        "Metadata Gradio gagal HTTP ${info.code}: ${rawInfo.take(1200)}"
                                                    } else {
                                                        val root = JSONObject(rawInfo)
                                                        val endpoints = root.optJSONObject("named_endpoints")
                                                        if (endpoints == null || endpoints.length() == 0) {
                                                            "Tidak ditemukan named_endpoints. Kunci metadata: " + root.keys().asSequence().toList().joinToString()
                                                        } else {
                                                            val report = StringBuilder("DETAIL ENDPOINT GENERATE ACE-STEP:\\n")
                                                            val keys = endpoints.keys()
                                                            while (keys.hasNext()) {
                                                                val name = keys.next()
                                                                val ep = endpoints.optJSONObject(name) ?: continue
                                                                val description = ep.optString("description")
                                                                val params = ep.optJSONArray("parameters")
                                                                val searchable = "$name $description".lowercase()
                                                                val relevant = listOf("lambda_4", "lambda_5", "lambda_6", "lambda_7", "lambda_8", "lambda_9", "handle_create_sample_wrapper", "handle_format_sample_wrapper", "process_source_audio_wrapper", "load_metadata", "generate", "cover", "repaint", "inference").any { searchable.contains(it) }
                                                                if (relevant) {
                                                                    report.append("\\nENDPOINT ").append(name).append("\\n")
                                                                    if (description.isNotBlank()) report.append("FUNGSI: ").append(description.take(300)).append("\\n")
                                                                    if (params != null) {
                                                                        for (i in 0 until params.length()) {
                                                                            val p = params.optJSONObject(i) ?: continue
                                                                            report.append("INPUT ").append(i + 1).append(": ")
                                                                                .append(p.optString("label").ifBlank { p.optString("parameter_name", "parameter") })
                                                                                .append(" | SCHEMA: ")
                                                                                .append(p.optJSONObject("parameter_type")?.toString() ?: p.optString("type", "unknown"))
                                                                                .append(" | DEFAULT: ").append(p.opt("parameter_default")?.toString() ?: "none")
                                                                                .append("\\n")
                                                                        }
                                                                    }
                                                                    val returns = ep.optJSONArray("returns")
                                                                    if (returns != null) {
                                                                        for (i in 0 until returns.length()) {
                                                                            report.append("OUTPUT ").append(i + 1).append(": ").append(returns.optJSONObject(i)?.toString() ?: returns.opt(i).toString()).append("\\n")
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                            report.toString().take(14000)
                                                        }
                                                    }
                                                }
                                            }.getOrElse { "Tidak dapat membaca metadata Gradio: ${it.message}" }
                                            val configInfo = runCatching {
                                                http.newCall(req("$base/config").get().build()).execute().use { cfg ->
                                                    val rawConfig = cfg.body?.string().orEmpty()
                                                    if (!cfg.isSuccessful) "CONFIG HTTP ${cfg.code}: ${rawConfig.take(500)}"
                                                    else {
                                                        val config = JSONObject(rawConfig)
                                                        val components = config.optJSONArray("components")
                                                        val labels = mutableMapOf<Int, String>()
                                                        if (components != null) for (ci in 0 until components.length()) {
                                                            val c = components.optJSONObject(ci) ?: continue
                                                            val props = c.optJSONObject("props")
                                                            val label = props?.optString("label").orEmpty()
                                                            labels[c.optInt("id")] = "${c.optString("type")}:${label.ifBlank { c.optString("type") }}"
                                                        }
                                                        val deps = config.optJSONArray("dependencies")
                                                        val out = StringBuilder("\\n\\nEVENT WIRING DARI /config:\\n")
                                                        if (deps != null) for (di in 0 until deps.length()) {
                                                            val dep = deps.optJSONObject(di) ?: continue
                                                            val inputs = dep.optJSONArray("inputs")
                                                            val outputs = dep.optJSONArray("outputs")
                                                            val inputLabels = mutableListOf<String>()
                                                            if (inputs != null) for (ii in 0 until inputs.length()) {
                                                                val id = inputs.optInt(ii, -1)
                                                                inputLabels.add(labels[id] ?: "component#$id")
                                                            }
                                                            val outputLabels = mutableListOf<String>()
                                                            if (outputs != null) for (oi in 0 until outputs.length()) {
                                                                val id = outputs.optInt(oi, -1)
                                                                outputLabels.add(labels[id] ?: "component#$id")
                                                            }
                                                            val apiName = dep.optString("api_name", "")
                                                            val joined = (inputLabels + outputLabels).joinToString(" ").lowercase()
                                                            val relevant = joined.contains("generate") || joined.contains("source audio") ||
                                                                joined.contains("generated audio") || joined.contains("status") ||
                                                                joined.contains("audio codes") || apiName.contains("generate", true) ||
                                                                apiName.contains("cover", true) || apiName.contains("repaint", true)
                                                            if (relevant) {
                                                                out.append("fn_index=").append(dep.optInt("id", di))
                                                                    .append(" api_name=").append(apiName)
                                                                    .append(" queue=").append(dep.optBoolean("queue", false))
                                                                    .append(" inputs=").append(inputLabels.joinToString(" | "))
                                                                    .append(" outputs=").append(outputLabels.joinToString(" | "))
                                                                    .append(" targets=").append(dep.optJSONArray("targets")?.toString().orEmpty()).append("\\n")
                                                            }
                                                        }
                                                        out.toString().take(9000)
                                                    }
                                                }
                                            }.getOrElse { "\\nCONFIG ERROR: ${it.message}" }
                                            error("REST /v1/music/generate tidak tersedia (HTTP ${r.code}). Endpoint metadata: $apiInfo$configInfo")
                                        }
                                        error("ACE-Step ${r.code}: $raw")
                                    }
                                    JSONObject(raw).optString("job_id").takeIf { it.isNotBlank() } ?: error("job_id tidak ditemukan: $raw")
                                }
                                var audioPath: String? = null
                                var state = "queued"
                                for (i in 0 until 450) {
                                    kotlinx.coroutines.delay(2000)
                                    val job = http.newCall(req("$base/v1/jobs/$jobId").get().build()).execute().use { r ->
                                        val raw = r.body?.string().orEmpty()
                                        if (!r.isSuccessful) error("Polling gagal ${r.code}: $raw")
                                        JSONObject(raw)
                                    }
                                    state = job.optString("status", "unknown")
                                    if (state == "failed") error("Generate gagal: ${job.optString("error")}")
                                    if (state == "succeeded") {
                                        val res = job.optJSONObject("result") ?: error("Hasil kosong.")
                                        audioPath = res.optString("first_audio_path").takeIf { it.isNotBlank() }
                                        if (audioPath == null) audioPath = res.optJSONArray("audio_paths")?.optString(0)
                                        break
                                    }
                                }
                                val path = audioPath ?: error("Waktu tunggu habis. Status: $state")
                                val url = if (path.startsWith("http")) path else "$base/${path.trimStart('/')}"
                                val out = File(cacheDir, "generated_${System.currentTimeMillis()}.mp3")
                                http.newCall(req(url).get().build()).execute().use { r ->
                                    if (!r.isSuccessful) error("Unduh audio gagal: ${r.code}")
                                    r.body?.byteStream()?.use { input -> out.outputStream().use { input.copyTo(it) } } ?: error("Audio hasil kosong.")
                                }
                                out
                            }
                            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(resultFile)))
                            player.prepare()
                            player.play()
                            complete(resultFile.absolutePath, "Berhasil! Musik AI selesai dan sedang diputar.")
                        } catch (e: Exception) {
                            complete(null, "Gagal: ${e.message ?: "Periksa token, kuota, atau antrean Hugging Face."}")
                        } finally {
                            temp?.delete()
                        }
                    }
                }
            )
        }
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}

@Composable
private fun StudioScreen(
    onCopyPrompt: (String) -> Unit,
    onOpenFreeAI: () -> Unit,
    onAudioSelected: (Uri) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onGenerate: (Uri, String, String, String, String, (String?, String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf("Belum ada audio dipilih") }
    var mode by remember { mutableStateOf("cover") }
    var genre by remember { mutableStateOf("Pop") }
    var prompt by remember { mutableStateOf("Ubah aransemen dan instrumen, pertahankan nuansa melodi.") }
    var hfToken by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Impor MP3/WAV untuk memulai.") }
    var generating by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            onAudioSelected(uri)
            audioName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio dipilih"
            status = "Audio berhasil dimuat. Tekan Play untuk memeriksa."
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB39DFF), background = Color(0xFF090B14), surface = Color(0xFF171A29)
    )) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF090B14))
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("AI MUSIC", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB39DFF))
            Text("GENERATOR STUDIO", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text("AI Cover • Remix • Recreate", color = Color.LightGray)

            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A29))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AUDIO SUMBER", color = Color.White)
                    Text(audioName, color = Color.LightGray)
                    Button(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Impor MP3 / WAV")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onPlay, enabled = selectedUri != null) { Text("Play") }
                        OutlinedButton(onClick = onPause, enabled = selectedUri != null) { Text("Pause") }
                    }
                }
            }

            Text("MODE GENERATE", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == "cover", onClick = { mode = "cover" }, label = { Text("AI Cover / Remix") })
                FilterChip(selected = mode == "recreate", onClick = { mode = "recreate" }, label = { Text("AI Recreate") })
            }
            Text(
                if (mode == "cover") "Mengubah aransemen sumber dengan mempertahankan struktur/melodi sejauh kemampuan model."
                else "Membuat komposisi baru dengan audio sumber sebagai referensi.",
                color = Color.LightGray,
                style = MaterialTheme.typography.bodySmall
            )

            Text("GENRE", color = Color.White)
            Box {
                OutlinedButton(onClick = { expanded = true }) { Text(genre) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf("Pop", "Rock", "EDM", "Jazz", "Acoustic", "R&B", "Dangdut", "Reggae", "Classical").forEach {
                        DropdownMenuItem(text = { Text(it) }, onClick = { genre = it; expanded = false })
                    }
                }
            }

            Text("ARAHAN MUSIK", color = Color.White)
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Contoh: jazz piano, tempo santai, bass lembut…") },
                minLines = 2
            )

            Text("AI GENERATOR GRATIS — ACE-STEP 1.5", color = Color.White)
            Text("Menggunakan API resmi Space ACE-Music di Hugging Face. Gratis selama kuota ZeroGPU akun tersedia; antrean dan batas mengikuti Hugging Face.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = hfToken, onValueChange = { hfToken = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Hugging Face Access Token") }, placeholder = { Text("hf_...") }, singleLine = true)
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/settings/tokens"))) }) { Text("Buat token gratis") }
            Button(
                onClick = {
                    val uri = selectedUri
                    if (uri == null) status = "Pilih audio sumber terlebih dahulu."
                    else if (!hfToken.startsWith("hf_")) status = "Masukkan token Hugging Face."
                    else {
                        generating = true
                        status = "Mengirim audio ke ACE-Step…"
                        onGenerate(uri, hfToken, mode, genre, prompt) { _, message ->
                            status = message
                            generating = false
                        }
                    }
                },
                enabled = selectedUri != null && hfToken.startsWith("hf_") && !generating,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (generating) "Sedang Generate…" else "GENERATE MUSIK AI GRATIS") }
            OutlinedButton(onClick = {
                val task = if (mode == "cover") "Create a cover/remix of the uploaded audio. Preserve recognizable melody where possible and change arrangement." else "Create an original composition inspired by the reference audio's mood and style, without copying its melody."
                onCopyPrompt("$task Genre: $genre. $prompt")
                status = "Prompt disalin."
            }, modifier = Modifier.fillMaxWidth()) { Text("Salin Prompt AI") }
            Text(status, color = if (status.startsWith("Gagal")) Color(0xFFFF8A80) else Color(0xFFFFD180))
            if (status.startsWith("Gagal")) {
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ACE-Step diagnostic", status))
                        Toast.makeText(context, "Hasil diagnostik disalin. Tempelkan di chat.", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("SALIN HASIL DIAGNOSTIK") }
            }
            Divider(color = Color.DarkGray)
            Text("STATUS ENGINE", color = Color.White)
            Text("Impor & preview audio: tersedia di aplikasi", color = Color.LightGray)
            Text("File yang sudah dipilih di aplikasi belum otomatis terkirim. Unggah ulang di demo; antrean dan ketersediaan mengikuti Hugging Face.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
            Text("Catatan: model AI tidak berjalan di HP Android biasa.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
        }
    }
}

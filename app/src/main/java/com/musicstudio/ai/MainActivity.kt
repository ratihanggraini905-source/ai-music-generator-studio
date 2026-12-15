package com.musicstudio.ai

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
                onGenerate = { uri, server, mode, genre, prompt, complete ->
                    lifecycleScope.launch {
                        var temp: File? = null
                        try {
                            complete(null, "Mengirim audio ke server AI…")
                            val resultUrl = withContext(Dispatchers.IO) {
                                val mimeType = contentResolver.getType(uri) ?: "audio/mpeg"
                                val extension = when {
                                    mimeType.contains("wav", ignoreCase = true) -> ".wav"
                                    mimeType.contains("flac", ignoreCase = true) -> ".flac"
                                    else -> ".mp3"
                                }
                                temp = File(cacheDir, "source_upload_${System.currentTimeMillis()}$extension")
                                contentResolver.openInputStream(uri)?.use { input ->
                                    temp!!.outputStream().use { output -> input.copyTo(output) }
                                } ?: error("Tidak dapat membaca file audio.")
                                val caption = "$genre. $prompt"
                                val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
                                    .addFormDataPart("caption", caption)
                                    .addFormDataPart("thinking", "true")
                                    .addFormDataPart("audio_format", "mp3")
                                    .addFormDataPart("model", "acestep-v15-turbo")
                                    .addFormDataPart("batch_size", "1")
                                if (mode == "cover") {
                                    builder.addFormDataPart("task_type", "cover")
                                    builder.addFormDataPart("audio_cover_strength", "0.8")
                                    builder.addFormDataPart("src_audio", temp!!.name, temp!!.asRequestBody(mimeType.toMediaType()))
                                } else {
                                    builder.addFormDataPart("task_type", "text2music")
                                    builder.addFormDataPart("reference_audio", temp!!.name, temp!!.asRequestBody(mimeType.toMediaType()))
                                }
                                val base = server.trim().trimEnd('/')
                                require(base.startsWith("https://")) { "Gunakan alamat HTTPS layanan AI." }
                                val request = Request.Builder().url("$base/v1/music/generate").post(builder.build()).build()
                                val jobId = http.newCall(request).execute().use { response ->
                                    val raw = response.body?.string().orEmpty()
                                    if (!response.isSuccessful) {
                                        val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                                        error(detail?.takeIf { it.isNotBlank() } ?: "ACE-Step menolak permintaan (HTTP " + response.code + ").")
                                    }
                                    JSONObject(raw).optString("job_id").takeIf { it.isNotBlank() } ?: error("Server tidak memberikan ID tugas.")
                                }
                                var audioPath: String? = null
                                var lastStatus = "queued"
                                for (attempt in 0 until 540) {
                                    delay(5000)
                                    val jobRequest = Request.Builder().url("$base/v1/jobs/$jobId").get().build()
                                    val jobJson = http.newCall(jobRequest).execute().use { response ->
                                        val raw = response.body?.string().orEmpty()
                                        if (!response.isSuccessful) error("Gagal memeriksa antrean AI (HTTP " + response.code + ").")
                                        JSONObject(raw)
                                    }
                                    lastStatus = jobJson.optString("status", "unknown")
                                    if (lastStatus == "failed") error(jobJson.optString("error").ifBlank { "Proses AI gagal." })
                                    if (lastStatus == "succeeded") {
                                        val result = jobJson.optJSONObject("result") ?: error("Hasil audio tidak ditemukan.")
                                        audioPath = result.optString("first_audio_path").takeIf { it.isNotBlank() }
                                        if (audioPath == null) {
                                            val paths = result.optJSONArray("audio_paths")
                                            if (paths != null && paths.length() > 0) audioPath = paths.optString(0)
                                        }
                                        if (audioPath == null) error("Server selesai tetapi tidak mengirim alamat audio.")
                                        break
                                    }
                                    withContext(Dispatchers.Main) { complete(null, "AI: $lastStatus • antrean " + jobJson.optInt("queue_position", 0)) }
                                }
                                val path = audioPath ?: error("Waktu tunggu habis. Status terakhir: $lastStatus")
                                if (path.startsWith("http")) path else "$base/${path.trimStart('/')}"
                            }
                            player.setMediaItem(MediaItem.fromUri(resultUrl))
                            player.prepare()
                            player.play()
                            complete(resultUrl, "Selesai. Hasil AI sedang diputar.")
                        } catch (e: Exception) {
                            complete(null, "Gagal: ${e.message ?: "Tidak dapat terhubung ke server AI."}")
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
    onOpenFreeAI: () -> Unit,
    onAudioSelected: (Uri) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onGenerate: (Uri, String, String, String, String, (String?, String) -> Unit) -> Unit
) {
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf("Belum ada audio dipilih") }
    var mode by remember { mutableStateOf("cover") }
    var genre by remember { mutableStateOf("Pop") }
    var prompt by remember { mutableStateOf("Ubah aransemen dan instrumen, pertahankan nuansa melodi.") }
    var server by remember { mutableStateOf("https://ace-music-ace-step-v1-5.hf.space") }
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

            Text("ALAMAT SERVER AI", color = Color.White)
            OutlinedTextField(
                value = server, onValueChange = { server = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("https://alamat-server-anda") }
            )
            Text("Server ACE-Step 1.5 harus aktif dan memiliki GPU. Alamat di atas hanya contoh lokal emulator.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)

            Button(
                onClick = {
                    val uri = selectedUri
                    if (uri == null) status = "Pilih audio sumber terlebih dahulu."
                    else {
                        generating = true
                        status = "Menghubungi server AI…"
                        onGenerate(uri, server, mode, genre, prompt) { resultUrl, message ->
                            status = message
                            if (resultUrl != null || message.startsWith("Gagal") || message.startsWith("Selesai")) generating = false
                        }
                    }
                },
                enabled = selectedUri != null && !generating,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (generating) "Sedang Generate…" else "Generate Music") }

            if (generating) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(status, color = if (status.startsWith("Gagal")) Color(0xFFFF8A80) else Color(0xFFFFD180))
            Divider(color = Color.DarkGray)
            Text("STATUS ENGINE", color = Color.White)
            Text("Impor & preview audio: tersedia di aplikasi", color = Color.LightGray)
            Text("AI langsung menggunakan endpoint publik ACE-Step. Jika endpoint sedang tidak tersedia, gunakan demo web sebagai alternatif.", color = Color.LightGray)
            OutlinedButton(onClick = onOpenFreeAI, modifier = Modifier.fillMaxWidth()) {
                Text("Buka ACE-Step AI Gratis Online")
            }
            Text("Alternatif browser: audio perlu diunggah manual. Endpoint publik dapat memiliki antrean, batas penggunaan, atau downtime.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
            Text("Endpoint publik gratis dapat memiliki antrean atau downtime. Audio referensi dikirim ke Hugging Face; gunakan audio yang Anda punya haknya.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
        }
    }
}

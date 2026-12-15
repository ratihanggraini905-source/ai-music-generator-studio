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
                                val base = server.trim().trimEnd('/')
                                require(base.startsWith("http://") || base.startsWith("https://")) {
                                    "Alamat server harus diawali http:// atau https://"
                                }
                                val body = MultipartBody.Builder()
                                    .setType(MultipartBody.FORM)
                                    .addFormDataPart("mode", mode)
                                    .addFormDataPart("genre", genre)
                                    .addFormDataPart("prompt", prompt)
                                    .addFormDataPart(
                                        "audio", temp!!.name,
                                        temp!!.asRequestBody(mimeType.toMediaType())
                                    ).build()
                                val request = Request.Builder().url("$base/generate").post(body).build()
                                http.newCall(request).execute().use { response ->
                                    val raw = response.body?.string().orEmpty()
                                    if (!response.isSuccessful) {
                                        val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                                        error(detail?.takeIf { it.isNotBlank() } ?: "Server error ${response.code}")
                                    }
                                    val json = JSONObject(raw)
                                    require(json.optBoolean("success")) { "Server tidak mengembalikan hasil audio." }
                                    val path = json.getString("audio_url")
                                    if (path.startsWith("http")) path else "$base/${path.trimStart('/')}"
                                }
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
    onCopyPrompt: (String) -> Unit,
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
    var server by remember { mutableStateOf("http://10.0.2.2:8000") }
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

            Text("AI GENERATOR GRATIS", color = Color.White)
            Text("Alur gratis: salin prompt dari pilihan mode/genre, buka demo ACE-Step, unggah audio secara manual, lalu tempel prompt. Tidak ada API berbayar.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)

            OutlinedButton(
                onClick = {
                    val task = if (mode == "cover") "Create a cover/remix of the uploaded reference audio. Preserve recognizable melodic and vocal elements where possible, but change the arrangement." else "Create a completely new original composition inspired by the reference audio's mood and style. Do not copy its melody."
                    val fullPrompt = "$task Genre: $genre. Additional direction: $prompt"
                    onCopyPrompt(fullPrompt)
                    status = "Prompt disalin. Buka demo, unggah audio sumber, lalu tempel prompt di kolom deskripsi."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Salin Prompt AI") }

            Button(
                onClick = {
                    status = "Membuka demo ACE-Step. Unggah audio sumber dan tempel prompt yang sudah disalin."
                    onOpenFreeAI()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Buka ACE-Step AI Gratis") }

            Text(status, color = if (status.startsWith("Gagal")) Color(0xFFFF8A80) else Color(0xFFFFD180))
            Divider(color = Color.DarkGray)
            Text("STATUS ENGINE", color = Color.White)
            Text("Impor & preview audio: tersedia di aplikasi", color = Color.LightGray)
            Text("File yang sudah dipilih di aplikasi belum otomatis terkirim. Unggah ulang di demo; antrean dan ketersediaan mengikuti Hugging Face.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
            Text("Catatan: model AI tidak berjalan di HP Android biasa.", color = Color(0xFFFFD180), style = MaterialTheme.typography.bodySmall)
        }
    }
}

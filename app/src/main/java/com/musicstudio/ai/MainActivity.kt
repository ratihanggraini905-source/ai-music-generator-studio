package com.musicstudio.ai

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
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val player = ExoPlayer.Builder(this).build()
        setContent { StudioScreen(
            onAudioSelected = { uri -> player.setMediaItem(MediaItem.fromUri(uri)); player.prepare() },
            onPlay = { player.play() }, onPause = { player.pause() }
        ) }
    }
}

@Composable
private fun StudioScreen(onAudioSelected: (Uri) -> Unit, onPlay: () -> Unit, onPause: () -> Unit) {
    var audioName by remember { mutableStateOf("No audio selected") }
    var mode by remember { mutableStateOf("AI Cover / Remix") }
    var genre by remember { mutableStateOf("Pop") }
    var message by remember { mutableStateOf("Import an audio file to begin.") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { onAudioSelected(uri); audioName = uri.lastPathSegment ?: "Selected audio"; message = "Audio loaded. Preview is ready." }
    }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB39DFF), background = Color(0xFF090B14), surface = Color(0xFF171A29)
    )) {
        Column(Modifier.fillMaxSize().background(Color(0xFF090B14)).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("AI MUSIC", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB39DFF))
            Text("GENERATOR STUDIO", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text("Reference-based music workspace", color = Color.LightGray)
            Spacer(Modifier.height(24.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171A29))) {
                Column(Modifier.padding(16.dp)) {
                    Text("SOURCE AUDIO", color = Color.White)
                    Text(audioName, color = Color.LightGray)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { picker.launch(arrayOf("audio/mpeg", "audio/wav", "audio/*")) }) { Text("Import MP3 / WAV") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onPlay) { Text("Play") }
                        OutlinedButton(onClick = onPause) { Text("Pause") }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("GENERATION MODE", color = Color.White)
            listOf("AI Cover / Remix", "AI Recreate").forEach { item ->
                FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item) })
            }
            Spacer(Modifier.height(12.dp))
            Text("GENRE", color = Color.White)
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) { Text(genre) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf("Pop","Rock","EDM","Jazz","Acoustic","R&B","Dangdut","Reggae","Classical").forEach {
                        DropdownMenuItem(text = { Text(it) }, onClick = { genre = it; expanded = false })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { message = "AI engine is not configured yet. Import and preview work; generation will activate after a compatible model/backend is connected." }, modifier = Modifier.fillMaxWidth()) { Text("Generate Music") }
            Text(message, color = Color(0xFFFFD180), modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(28.dp))
            Text("ENGINE STATUS", color = Color.White)
            Text("Local audio import & playback: available", color = Color.LightGray)
            Text("AI generation backend: not connected", color = Color.LightGray)
        }
    }
}

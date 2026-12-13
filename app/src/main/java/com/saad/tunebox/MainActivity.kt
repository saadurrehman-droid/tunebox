package com.saad.tunebox

import android.Manifest
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF1DB954))) {
                Surface(Modifier.fillMaxSize()) { App(Library(applicationContext)) }
            }
        }
    }
}

@Composable
fun App(lib: Library) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var songs by remember { mutableStateOf(lib.load()) }
    var q by remember { mutableStateOf("") }
    var ctl by remember { mutableStateOf<MediaController?>(null) }
    var cur by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(0L) }
    var dur by remember { mutableStateOf(0L) }
    var shuf by remember { mutableStateOf(false) }
    var rep by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us: List<Uri> ->
        if (us.isNotEmpty()) scope.launch {
            busy = true
            songs = withContext(Dispatchers.IO) { lib.add(us) }
            busy = false
        }
    }

    DisposableEffect(Unit) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        f.addListener({
            val c = f.get()
            ctl = c
            playing = c.isPlaying
            cur = c.currentMediaItem?.mediaId
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onMediaItemTransition(m: MediaItem?, reason: Int) { cur = m?.mediaId }
            })
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { MediaController.releaseFuture(f) }
    }
    LaunchedEffect(ctl) {
        while (true) {
            ctl?.let { pos = it.currentPosition; dur = maxOf(it.duration, 0L) }
            delay(500)
        }
    }

    fun playAt(i: Int) {
        val c = ctl ?: return
        c.setMediaItems(songs.map {
            MediaItem.Builder().setMediaId(it.id).setUri(Uri.fromFile(File(it.path)))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist("TuneBox").build()).build()
        }, i, 0L)
        c.shuffleModeEnabled = shuf
        c.repeatMode = if (rep) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        c.prepare(); c.play()
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("TuneBox", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(onClick = { pick.launch(arrayOf("audio/*")) }) { Text(if (busy) "Saving…" else "+ Add songs") }
        }
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
            placeholder = { Text("Search") }, singleLine = true)
        LazyColumn(Modifier.weight(1f)) {
            if (songs.isEmpty()) item { Text("No songs yet. Tap + Add songs to save music on this phone.", Modifier.padding(24.dp)) }
            items(songs.filter { it.title.contains(q, true) }, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().clickable { playAt(songs.indexOf(s)) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(s.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (s.id == cur) MaterialTheme.colorScheme.primary else Color.Unspecified)
                    TextButton(onClick = {
                        ctl?.let { c ->
                            for (i in 0 until c.mediaItemCount) if (c.getMediaItemAt(i).mediaId == s.id) { c.removeMediaItem(i); break }
                        }
                        scope.launch { songs = withContext(Dispatchers.IO) { lib.delete(s) } }
                    }) { Text("✕") }
                }
            }
        }
        Text(songs.firstOrNull { it.id == cur }?.title ?: "Nothing playing", maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Slider(value = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { ctl?.seekTo((it * dur).toLong()) })
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            val on = MaterialTheme.colorScheme.primary
            val off = MaterialTheme.colorScheme.onSurface
            TextButton({ shuf = !shuf; ctl?.shuffleModeEnabled = shuf }) { Text("⇄", color = if (shuf) on else off) }
            TextButton({ ctl?.seekToPrevious() }) { Text("⏮") }
            Button({ val c = ctl; if (c != null) { if (cur == null) playAt(0) else if (playing) c.pause() else c.play() } }) {
                Text(if (playing) "⏸" else "▶")
            }
            TextButton({ ctl?.seekToNext() }) { Text("⏭") }
            TextButton({
                rep = !rep
                ctl?.repeatMode = if (rep) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            }) { Text("↻", color = if (rep) on else off) }
        }
    }
}

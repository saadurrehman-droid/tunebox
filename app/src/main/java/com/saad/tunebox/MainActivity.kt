package com.saad.tunebox

import android.Manifest
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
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
        val prefs = getSharedPreferences("tunebox", MODE_PRIVATE)
        setContent {
            val lib = remember { Library(applicationContext) }
            var ti by remember { mutableStateOf(prefs.getInt("theme", 0).coerceIn(0, themes.size - 1)) }
            MaterialTheme(colorScheme = scheme(themes[ti])) {
                Surface(Modifier.fillMaxSize()) {
                    App(lib, ti) { ti = it; prefs.edit().putInt("theme", it).apply() }
                }
            }
        }
    }
}

private val REPEAT = intArrayOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE)

@Composable
fun App(lib: Library, themeIdx: Int, onTheme: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ctl by remember { mutableStateOf<MediaController?>(null) }
    var cur by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(0L) }
    var dur by remember { mutableStateOf(0L) }
    var shuf by remember { mutableStateOf(false) }
    var rep by remember { mutableStateOf(0) }
    var qv by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var q by remember { mutableStateOf("") }
    var openPl by remember { mutableStateOf<String?>(null) }
    var showNow by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var addTo by remember { mutableStateOf<Song?>(null) }
    var newPl by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us: List<Uri> ->
        if (us.isNotEmpty()) scope.launch {
            busy = true
            val l = withContext(Dispatchers.IO) { lib.importUris(us) }
            lib.addSongs(l)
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
            shuf = c.shuffleModeEnabled
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onMediaItemTransition(m: MediaItem?, reason: Int) { cur = m?.mediaId; qv++ }
                override fun onTimelineChanged(t: Timeline, reason: Int) { qv++ }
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

    fun item(s: Song): MediaItem = MediaItem.Builder().setMediaId(s.id).setUri(Uri.fromFile(File(s.path)))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setAlbumTitle(s.album)
            .apply { s.art?.let { setArtworkUri(Uri.fromFile(File(it))) } }.build()).build()

    fun playList(l: List<Song>, i: Int) {
        val c = ctl ?: return
        c.setMediaItems(l.map { item(it) }, i, 0L)
        c.prepare(); c.play()
    }
    fun dropFromQueue(id: String) {
        ctl?.let { c -> for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == id) c.removeMediaItem(i) }
    }
    fun actions(s: Song, extra: List<Pair<String, () -> Unit>> = emptyList()): List<Pair<String, () -> Unit>> =
        extra + listOf<Pair<String, () -> Unit>>(
            "Play next" to {
                val c = ctl
                if (c == null || c.mediaItemCount == 0) playList(listOf(s), 0)
                else c.addMediaItem(c.currentMediaItemIndex + 1, item(s))
            },
            "Add to queue" to {
                val c = ctl
                if (c == null || c.mediaItemCount == 0) playList(listOf(s), 0) else c.addMediaItem(item(s))
            },
            (if (s.fav) "Remove favorite" else "Favorite") to { lib.toggleFav(s.id) },
            "Add to playlist" to { addTo = s },
            "Delete" to { dropFromQueue(s.id); lib.delete(s) }
        )
    fun toggle() {
        val c = ctl ?: return
        if (cur == null) { if (lib.songs.isNotEmpty()) playList(lib.songs, 0) } else if (playing) c.pause() else c.play()
    }

    val songs = lib.songs
    val curSong = songs.firstOrNull { it.id == cur }
    val filtered = remember(songs, q) {
        songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }
    }
    val queue = remember(qv, ctl) {
        ctl?.let { c -> (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId } } ?: emptyList()
    }
    val curIdx = remember(qv, ctl, cur) { ctl?.currentMediaItemIndex ?: 0 }

    BackHandler(enabled = showNow || openPl != null) { if (showNow) showNow = false else openPl = null }

    if (showNow && curSong != null) {
        NowPlaying(curSong, playing, pos, dur, shuf, rep,
            onClose = { showNow = false },
            onQueue = { showNow = false; tab = 3 },
            onFav = { lib.toggleFav(curSong.id) },
            onToggle = { toggle() },
            onPrev = { ctl?.seekToPrevious() },
            onNext = { ctl?.seekToNext() },
            onShuf = { shuf = !shuf; ctl?.shuffleModeEnabled = shuf },
            onRep = { rep = (rep + 1) % 3; ctl?.repeatMode = REPEAT[rep] },
            onSeek = { ctl?.seekTo((it * dur).toLong()) })
    } else Scaffold(bottomBar = {
        Column {
            if (curSong != null) MiniPlayer(curSong, playing, { showNow = true }, { toggle() }, { ctl?.seekToNext() })
            NavigationBar {
                val names = listOf("Library", "Favorites", "Playlists", "Queue")
                val icons = listOf("♪", "♥", "☰", "⏭")
                names.forEachIndexed { i, n ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i; openPl = null },
                        icon = { Text(icons[i]) }, label = { Text(n) })
                }
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("TuneBox", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showTheme = true }) { Text("🎨") }
                        Button(onClick = { pick.launch(arrayOf("audio/*")) }) { Text(if (busy) "Saving…" else "+ Add songs") }
                    }
                    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        placeholder = { Text("Search title, artist, album") }, singleLine = true)
                    SongList(filtered, cur, if (songs.isEmpty()) "No songs yet. Tap + Add songs." else "No matches.",
                        { playList(filtered, it) }, { actions(it) })
                }
                1 -> {
                    val favs = songs.filter { it.fav }
                    Text("Favorites", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
                    SongList(favs, cur, "No favorites yet. Use ⋮ → Favorite on any song.", { playList(favs, it) }, { actions(it) })
                }
                2 -> {
                    val pl = lib.playlists.firstOrNull { it.id == openPl }
                    if (pl == null) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Playlists", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                            Button(onClick = { newName = ""; newPl = true }) { Text("+ New") }
                        }
                        if (lib.playlists.isEmpty()) Text("No playlists yet.", Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(Modifier.fillMaxSize()) {
                            itemsIndexed(lib.playlists, key = { _, p -> p.id }) { _, p ->
                                Row(Modifier.fillMaxWidth().clickable { openPl = p.id }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("☰", color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(16.dp))
                                    Column {
                                        Text(p.name)
                                        Text("${p.songs.size} songs", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    } else {
                        val l = lib.songsOf(pl)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { openPl = null }) { Text("‹ Back") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { lib.deletePlaylist(pl.id); openPl = null }) { Text("Delete playlist") }
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pl.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                            if (l.isNotEmpty()) Button(onClick = { playList(l, 0) }) { Text("▶ Play all") }
                        }
                        SongList(l, cur, "Empty. Use ⋮ → Add to playlist on any song.", { playList(l, it) },
                            { s -> actions(s, listOf<Pair<String, () -> Unit>>("Remove from playlist" to { lib.removeFromPlaylist(pl.id, s.id) })) })
                    }
                }
                else -> {
                    Text("Up next", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
                    if (queue.isEmpty()) Text("Queue is empty. Play a song, or use ⋮ → Add to queue.", Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(queue) { i, id ->
                            val s = songs.firstOrNull { it.id == id }
                            if (s != null) Row(Modifier.fillMaxWidth().clickable { ctl?.seekToDefaultPosition(i); ctl?.play() }
                                .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Art(s.art, Modifier.size(44.dp), 4)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (i == curIdx) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified)
                                    Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { ctl?.removeMediaItem(i) }) { Text("✕") }
                            }
                        }
                    }
                }
            }
        }
    }

    val target = addTo
    if (target != null && !newPl) AlertDialog(onDismissRequest = { addTo = null },
        title = { Text("Add to playlist") },
        text = {
            Column {
                lib.playlists.forEach { p ->
                    TextButton(onClick = { lib.addToPlaylist(p.id, target.id); addTo = null }) { Text(p.name) }
                }
                TextButton(onClick = { newName = ""; newPl = true }) { Text("+ New playlist") }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = { addTo = null }) { Text("Close") } })
    if (newPl) AlertDialog(onDismissRequest = { newPl = false; addTo = null },
        title = { Text("New playlist") },
        text = { OutlinedTextField(newName, { newName = it }, singleLine = true, placeholder = { Text("Name") }) },
        confirmButton = {
            TextButton(onClick = {
                val id = lib.newPlaylist(newName)
                addTo?.let { lib.addToPlaylist(id, it.id) }
                addTo = null; newPl = false
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = { newPl = false; addTo = null }) { Text("Cancel") } })
    if (showTheme) AlertDialog(onDismissRequest = { showTheme = false },
        title = { Text("Theme") },
        text = {
            Column {
                themes.forEachIndexed { i, t ->
                    TextButton(onClick = { onTheme(i); showTheme = false }) { Text((if (i == themeIdx) "✓ " else "") + t.name) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = { showTheme = false }) { Text("Close") } })
}

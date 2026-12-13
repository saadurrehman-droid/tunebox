package com.saad.tunebox

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Th(val name: String, val dark: Boolean, val primary: Color, val bg: Color, val surf: Color)

val themes = listOf(
    Th("Green", true, Color(0xFF1DB954), Color(0xFF121212), Color(0xFF1E1E1E)),
    Th("Purple", true, Color(0xFFB388FF), Color(0xFF0F0A1A), Color(0xFF1C1530)),
    Th("Ocean", true, Color(0xFF40C4FF), Color(0xFF08131C), Color(0xFF11222F)),
    Th("AMOLED red", true, Color(0xFFFF5252), Color(0xFF000000), Color(0xFF151515)),
    Th("Light", false, Color(0xFF1DB954), Color(0xFFFFFFFF), Color(0xFFF0F0F0))
)

fun scheme(t: Th) =
    if (t.dark) darkColorScheme(primary = t.primary, onPrimary = Color.Black, background = t.bg, surface = t.bg, surfaceVariant = t.surf)
    else lightColorScheme(primary = t.primary, onPrimary = Color.Black, background = t.bg, surface = t.bg, surfaceVariant = t.surf)

fun fmt(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

@Composable
fun Art(path: String?, m: Modifier, sample: Int) {
    val bmp = remember(path) {
        path?.let {
            runCatching {
                BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(8.dp)
    if (bmp != null) Image(bmp, null, m.clip(shape), contentScale = ContentScale.Crop)
    else Box(m.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text("♪", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SongRow(s: Song, cur: Boolean, onClick: () -> Unit, actions: List<Pair<String, () -> Unit>>) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Art(s.art, Modifier.size(48.dp), 4)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (cur) MaterialTheme.colorScheme.primary else Color.Unspecified)
            Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (s.fav) Text("♥", color = MaterialTheme.colorScheme.primary)
        Box {
            TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 20.sp) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                actions.forEach { (label, f) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; f() })
                }
            }
        }
    }
}

@Composable
fun SongList(l: List<Song>, curId: String?, empty: String, onPlay: (Int) -> Unit,
             actions: (Song) -> List<Pair<String, () -> Unit>>) {
    if (l.isEmpty()) Text(empty, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(l, key = { _, s -> s.id }) { i, s -> SongRow(s, s.id == curId, { onPlay(i) }, actions(s)) }
    }
}

@Composable
fun MiniPlayer(s: Song, playing: Boolean, onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(s.art, Modifier.size(44.dp), 4)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onToggle) { Text(if (playing) "⏸" else "▶", fontSize = 22.sp) }
            TextButton(onClick = onNext) { Text("⏭", fontSize = 22.sp) }
        }
    }
}

@Composable
fun NowPlaying(s: Song, playing: Boolean, pos: Long, dur: Long, shuf: Boolean, rep: Int,
               onClose: () -> Unit, onQueue: () -> Unit, onFav: () -> Unit, onToggle: () -> Unit,
               onPrev: () -> Unit, onNext: () -> Unit, onShuf: () -> Unit, onRep: () -> Unit,
               onSeek: (Float) -> Unit) {
    val p = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.onSurface
    val mu = MaterialTheme.colorScheme.onSurfaceVariant
    var drag by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(p.copy(alpha = 0.35f), MaterialTheme.colorScheme.background)))
        .padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("⌄  Close") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onQueue) { Text("Up next ☰") }
        }
        Spacer(Modifier.height(8.dp))
        Art(s.art, Modifier.fillMaxWidth().aspectRatio(1f), 1)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.artist, color = mu, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.album.isNotEmpty()) Text(s.album, style = MaterialTheme.typography.bodySmall, color = mu, maxLines = 1)
            }
            TextButton(onClick = onFav) { Text(if (s.fav) "♥" else "♡", fontSize = 28.sp, color = p) }
        }
        Slider(value = drag ?: (if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f),
            onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let(onSeek); drag = null })
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(pos), fontSize = 12.sp, color = mu)
            Spacer(Modifier.weight(1f))
            Text(fmt(dur), fontSize = 12.sp, color = mu)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            TextButton(onClick = onShuf) { Text("⇄", fontSize = 24.sp, color = if (shuf) p else off) }
            TextButton(onClick = onPrev) { Text("⏮", fontSize = 28.sp) }
            Button(onClick = onToggle, modifier = Modifier.size(72.dp), shape = CircleShape,
                contentPadding = PaddingValues(0.dp)) { Text(if (playing) "⏸" else "▶", fontSize = 28.sp) }
            TextButton(onClick = onNext) { Text("⏭", fontSize = 28.sp) }
            TextButton(onClick = onRep) { Text(if (rep == 2) "🔂" else "↻", fontSize = 24.sp, color = if (rep > 0) p else off) }
        }
    }
}

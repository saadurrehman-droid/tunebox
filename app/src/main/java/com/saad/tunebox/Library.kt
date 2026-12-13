package com.saad.tunebox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Song(val id: String, val title: String, val artist: String, val album: String,
                val path: String, val art: String?, val fav: Boolean)
data class Playlist(val id: String, val name: String, val songs: List<String>)

class Library(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "songs").apply { mkdirs() }
    private val artDir = File(ctx.filesDir, "art").apply { mkdirs() }
    private val idx = File(ctx.filesDir, "library2.json")

    var songs by mutableStateOf(listOf<Song>())
        private set
    var playlists by mutableStateOf(listOf<Playlist>())
        private set

    init { load() }

    private fun load() {
        if (!idx.exists()) return
        runCatching {
            val o = JSONObject(idx.readText())
            val sa = o.getJSONArray("songs")
            songs = (0 until sa.length()).map { sa.getJSONObject(it) }.map {
                Song(it.getString("id"), it.getString("title"), it.optString("artist"), it.optString("album"),
                    it.getString("path"), it.optString("art").ifEmpty { null }, it.optBoolean("fav"))
            }.filter { File(it.path).exists() }
            val pa = o.getJSONArray("playlists")
            playlists = (0 until pa.length()).map { pa.getJSONObject(it) }.map { p ->
                val a = p.getJSONArray("songs")
                Playlist(p.getString("id"), p.getString("name"), (0 until a.length()).map { a.getString(it) })
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        val sa = JSONArray()
        songs.forEach {
            sa.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist)
                .put("album", it.album).put("path", it.path).put("art", it.art ?: "").put("fav", it.fav))
        }
        val pa = JSONArray()
        playlists.forEach {
            pa.put(JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songs)))
        }
        o.put("songs", sa).put("playlists", pa)
        idx.writeText(o.toString())
    }

    /** Runs on a background thread: copies files and reads tags + cover art. */
    fun importUris(uris: List<Uri>): List<Song> {
        val out = mutableListOf<Song>()
        for (u in uris) {
            var name = "song"
            ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) name = c.getString(i)
            }
            val id = UUID.randomUUID().toString()
            val f = File(dir, id)
            ctx.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            var title = name.substringBeforeLast('.').replace('_', ' ')
            var artist = "Unknown artist"
            var album = ""
            var art: String? = null
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(f.absolutePath)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                val b = r.embeddedPicture
                if (b != null) {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(b, 0, b.size, o)
                    var s = 1
                    while (o.outWidth / s > 700) s *= 2
                    val bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
                    if (bm != null) {
                        val af = File(artDir, "$id.jpg")
                        af.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                        art = af.absolutePath
                    }
                }
            } catch (e: Exception) {
            } finally {
                runCatching { r.release() }
            }
            out.add(Song(id, title, artist, album, f.absolutePath, art, false))
        }
        return out
    }

    fun addSongs(l: List<Song>) { songs = songs + l; save() }
    fun toggleFav(id: String) { songs = songs.map { if (it.id == id) it.copy(fav = !it.fav) else it }; save() }
    fun delete(s: Song) {
        File(s.path).delete(); s.art?.let { File(it).delete() }
        songs = songs.filter { it.id != s.id }
        playlists = playlists.map { it.copy(songs = it.songs - s.id) }
        save()
    }
    fun newPlaylist(name: String): String {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "Playlist" }, emptyList())
        playlists = playlists + p; save(); return p.id
    }
    fun addToPlaylist(pid: String, sid: String) {
        playlists = playlists.map { if (it.id == pid && sid !in it.songs) it.copy(songs = it.songs + sid) else it }; save()
    }
    fun removeFromPlaylist(pid: String, sid: String) {
        playlists = playlists.map { if (it.id == pid) it.copy(songs = it.songs - sid) else it }; save()
    }
    fun deletePlaylist(pid: String) { playlists = playlists.filter { it.id != pid }; save() }
    fun songsOf(p: Playlist): List<Song> = p.songs.mapNotNull { id -> songs.firstOrNull { it.id == id } }
}

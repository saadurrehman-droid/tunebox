package com.saad.tunebox

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Song(val id: String, val title: String, val path: String)

class Library(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "songs").apply { mkdirs() }
    private val idx = File(ctx.filesDir, "library.json")

    fun load(): List<Song> {
        if (!idx.exists()) return emptyList()
        val a = JSONArray(idx.readText())
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Song(it.getString("id"), it.getString("title"), it.getString("path")) }
            .filter { File(it.path).exists() }
    }

    private fun save(l: List<Song>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("path", it.path)) }
        idx.writeText(a.toString())
    }

    fun add(uris: List<Uri>): List<Song> {
        val l = load().toMutableList()
        for (u in uris) {
            var name = "song"
            ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) name = c.getString(i)
            }
            val id = UUID.randomUUID().toString()
            val f = File(dir, id)
            ctx.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            l.add(Song(id, name.substringBeforeLast('.').replace('_', ' '), f.absolutePath))
        }
        save(l)
        return l
    }

    fun delete(s: Song): List<Song> {
        File(s.path).delete()
        val l = load().filter { it.id != s.id }
        save(l)
        return l
    }
}

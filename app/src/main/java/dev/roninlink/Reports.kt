package dev.roninlink

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File

/** Issues reported by voice while riding (menu REPORT, 0.20): text + what the bike was doing, one JSON per line. */
object Reports {
    data class Report(val timeMs: Long, val context: String, val text: String)

    val version = MutableStateFlow(0)
    private fun file(c: Context) = File(c.filesDir, "reports.jsonl")

    fun add(c: Context, context: String, text: String) {
        runCatching {
            val j = JSONObject().put("t", System.currentTimeMillis()).put("ctx", context).put("text", text)
            val lines = (if (file(c).exists()) file(c).readLines().filter { it.isNotBlank() } else emptyList()) + j.toString()
            file(c).writeText(lines.takeLast(200).joinToString("\n", postfix = "\n"))
        }
        version.value++
    }

    fun load(c: Context): List<Report> = runCatching {
        file(c).readLines().filter { it.isNotBlank() }.map { l -> JSONObject(l).let { Report(it.getLong("t"), it.optString("ctx"), it.optString("text")) } }
    }.getOrDefault(emptyList())
}

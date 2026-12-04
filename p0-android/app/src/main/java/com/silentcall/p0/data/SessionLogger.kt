package com.silentcall.p0.data

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.silentcall.p0.util.Files
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SessionLogger(private val context: Context) {

    private val events = JSONArray()
    private val levels = JSONArray()
    private var lastLevelAt = 0L
    private val startElapsed = SystemClock.elapsedRealtime()

    fun event(type: String, vararg data: Pair<String, Any?>) {
        val payload = JSONObject()
        data.forEach { (key, value) ->
            if (value != null) payload.put(key, value)
        }
        events.put(
            JSONObject()
                .put("t_ms", SystemClock.elapsedRealtime() - startElapsed)
                .put("type", type)
                .put("data", payload)
        )
    }

    fun level(db: Float, voice: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLevelAt < 200) return
        lastLevelAt = now
        levels.put(
            JSONArray()
                .put(now - startElapsed)
                .put(String.format(java.util.Locale.US, "%.1f", db))
                .put(if (voice) 1 else 0)
        )
    }

    fun write(
        outcome: String,
        wav: File?,
        extra: Map<String, Any?>
    ): File? {
        val root = JSONObject()
            .put("app", "SilentCall P0")
            .put("version", "0.1.0")
            .put("outcome", outcome)
            .put("started_elapsed_ms", startElapsed)
            .put("device", JSONObject()
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("android_release", Build.VERSION.RELEASE)
                .put("sdk_int", Build.VERSION.SDK_INT)
                .put("display", Build.DISPLAY)
                .put("incremental", Build.VERSION.INCREMENTAL))
            .put("wav_path", wav?.absolutePath ?: "")
            .put("wav_bytes", wav?.length() ?: 0L)
            .put("events", events)
            .put("levels", levels)

        val extraJson = JSONObject()
        extra.forEach { (key, value) ->
            if (value != null) extraJson.put(key, value)
        }
        root.put("extra", extraJson)

        return runCatching {
            val file = File(Files.logsDir(context), "p0_${Files.newSessionId()}.json")
            file.writeText(root.toString(2))
            file
        }.getOrNull()
    }
}

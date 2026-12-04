package com.silentcall.p0.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.silentcall.p0.util.Files
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import kotlin.math.log10
import kotlin.math.sqrt

class AudioRecorder(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 1600 // 100 ms
    }

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var output: FileOutputStream? = null

    @Volatile
    private var running = false

    var file: File? = null
        private set

    var usedSource: String = ""
        private set

    var usedSourceValue: Int = 0
        private set

    var totalSamples: Long = 0L
        private set

    var onFrame: ((Float) -> Unit)? = null

    fun start(preferred: String): Boolean {
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
        if (permission != PackageManager.PERMISSION_GRANTED) return false

        val candidates = candidates(preferred)
        for ((name, source) in candidates) {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) continue

            val bufferSize = maxOf(minBuffer * 2, FRAME_SAMPLES * 2 * 4)
            val rec = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull() ?: continue

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                continue
            }

            val started = runCatching { rec.startRecording() }.isSuccess &&
                rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
            if (!started) {
                runCatching { rec.release() }
                continue
            }

            record = rec
            usedSource = name
            usedSourceValue = source
            break
        }

        val rec = record ?: return false

        val dir = Files.recordingsDir(context)
        val outFile = File(dir, "p0_${Files.newSessionId()}.wav")
        file = outFile
        totalSamples = 0

        val stream = runCatching { FileOutputStream(outFile) }.getOrNull()
        if (stream == null) {
            runCatching { rec.release() }
            record = null
            file = null
            return false
        }
        output = stream
        val headerWritten = runCatching { writeHeader(stream, 0) }.isSuccess
        if (!headerWritten) {
            runCatching { stream.close() }
            runCatching { rec.release() }
            record = null
            file = null
            output = null
            return false
        }

        running = true
        thread = Thread({
            val buffer = ShortArray(FRAME_SAMPLES)
            val bytes = ByteArray(FRAME_SAMPLES * 2)
            while (running) {
                val count = runCatching { rec.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                if (count <= 0) {
                    if (count == AudioRecord.ERROR_DEAD_OBJECT || count == AudioRecord.ERROR_INVALID_OPERATION) {
                        break
                    }
                    continue
                }

                var sum = 0.0
                for (i in 0 until count) {
                    val sample = buffer[i]
                    val normalized = sample / 32768.0
                    sum += normalized * normalized
                    val value = sample.toInt()
                    bytes[i * 2] = (value and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
                }

                synchronized(this@AudioRecorder) {
                    runCatching { output?.write(bytes, 0, count * 2) }
                    totalSamples += count
                }

                val rms = sqrt(sum / count)
                val db = if (rms <= 1e-7) -90f else (20.0 * log10(rms)).toFloat()
                onFrame?.invoke(db)
            }
        }, "p0-audio-recorder").also { it.start() }

        return true
    }

    fun stop(): File? {
        running = false
        runCatching { record?.stop() }
        runCatching { thread?.join(1500) }
        thread = null
        runCatching { record?.release() }
        record = null

        synchronized(this) {
            runCatching { output?.flush() }
            runCatching { output?.close() }
            output = null

            val f = file
            if (f != null && f.exists()) {
                val dataLength = (totalSamples * 2).toInt()
                runCatching {
                    RandomAccessFile(f, "rw").use { raf ->
                        raf.seek(4)
                        writeIntLE(raf, 36 + dataLength)
                        raf.seek(40)
                        writeIntLE(raf, dataLength)
                    }
                }
            }
        }
        onFrame = null
        return file
    }

    fun durationMs(): Long = totalSamples * 1000 / SAMPLE_RATE

    private fun candidates(preferred: String): List<Pair<String, Int>> {
        val all = listOf(
            "UNPROCESSED" to MediaRecorder.AudioSource.UNPROCESSED,
            "VOICE_RECOGNITION" to MediaRecorder.AudioSource.VOICE_RECOGNITION,
            "MIC" to MediaRecorder.AudioSource.MIC
        )
        val first = all.firstOrNull { it.first == preferred }
        return if (first != null) listOf(first) + all.filter { it.first != preferred } else all
    }

    private fun writeHeader(out: OutputStream, dataLength: Int) {
        val totalLength = 36 + dataLength
        out.write("RIFF".toByteArray())
        out.write(le32(totalLength))
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        out.write(le32(16))
        out.write(le16(1))
        out.write(le16(1))
        out.write(le32(SAMPLE_RATE))
        out.write(le32(SAMPLE_RATE * 2))
        out.write(le16(2))
        out.write(le16(16))
        out.write("data".toByteArray())
        out.write(le32(dataLength))
        out.flush()
    }

    private fun le32(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte()
    )

    private fun le16(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte()
    )

    private fun writeIntLE(raf: RandomAccessFile, value: Int) {
        raf.write(le32(value))
    }
}

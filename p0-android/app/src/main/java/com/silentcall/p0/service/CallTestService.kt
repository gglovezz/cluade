package com.silentcall.p0.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.silentcall.p0.AppState
import com.silentcall.p0.MainActivity
import com.silentcall.p0.audio.AudioRecorder
import com.silentcall.p0.audio.TtsPlayer
import com.silentcall.p0.audio.VadDetector
import com.silentcall.p0.call.CallController
import com.silentcall.p0.data.P0_SCRIPT
import com.silentcall.p0.data.SessionLogger
import com.silentcall.p0.util.Files
import java.io.File

class CallTestService : Service() {

    companion object {
        const val ACTION_START = "com.silentcall.p0.action.START"
        const val ACTION_STOP = "com.silentcall.p0.action.STOP"
        const val ACTION_NEXT = "com.silentcall.p0.action.NEXT"
        const val ACTION_SPEAKER_CONFIRMED = "com.silentcall.p0.action.SPEAKER_CONFIRMED"

        const val EXTRA_NUMBER = "number"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_STREAM = "stream"
        const val EXTRA_AUTO_SPEAKER = "autoSpeaker"

        private const val CHANNEL_ID = "p0_call"
        private const val NOTIFICATION_ID = 1001

        private const val SILENCE_MS = 30_000L
        private const val MAX_QUESTION_MS = 60_000L
        private const val MAX_CALL_MS = 180_000L
        private const val WARN_MS = 150_000L
        private const val TTS_TIMEOUT_MS = 20_000L
    }

    private val handler = Handler(Looper.getMainLooper())

    private var recorder: AudioRecorder? = null
    private var tts: TtsPlayer? = null
    private var callController: CallController? = null
    private var overlay: OverlayController? = null
    private var logger: SessionLogger? = null
    private var wavFile: File? = null

    @Volatile
    private var active = false

    @Volatile
    private var awaitingAnswer = false

    @Volatile
    private var lastVoiceAt = 0L

    private var questionStart = 0L
    private var startedAt = 0L
    private var answeredAt = 0L
    private var questionIndex = 0
    private var questions: List<String> = emptyList()
    private var turnsStarted = false
    private var finishing = false
    private var ended = false
    private var warned = false
    private var speakerOn = false
    private var autoSpeaker = true
    private var sourceName = "VOICE_RECOGNITION"
    private var streamIndex = 0
    private var speaking = false
    private var speakStart = 0L
    private var pendingDone: (() -> Unit)? = null
    private var ttsWaitAttempts = 0
    private var lastUiLevelAt = 0L
    private var numberForLog = ""
    private var sawCallActivity = false
    private val vad = VadDetector()

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSession(intent)
            ACTION_NEXT -> if (!turnsStarted) beginTurns() else advance("manual_next")
            ACTION_SPEAKER_CONFIRMED -> confirmSpeaker()
            ACTION_STOP -> finishSession("manual_stop")
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startSession(intent: Intent) {
        if (active) return

        // The service instance may survive a previous stopSelf briefly; reset all per-session state.
        ended = false
        finishing = false
        turnsStarted = false
        questionIndex = 0
        questions = emptyList()
        answeredAt = 0L
        questionStart = 0L
        warned = false
        speakerOn = false
        speaking = false
        pendingDone = null
        ttsWaitAttempts = 0
        lastVoiceAt = 0L
        sawCallActivity = false
        vad.reset()

        numberForLog = maskNumber(intent.getStringExtra(EXTRA_NUMBER).orEmpty())
        sourceName = intent.getStringExtra(EXTRA_SOURCE) ?: "VOICE_RECOGNITION"
        streamIndex = intent.getIntExtra(EXTRA_STREAM, 0)
        autoSpeaker = intent.getBooleanExtra(EXTRA_AUTO_SPEAKER, true)

        logger = SessionLogger(this)
        startedAt = SystemClock.elapsedRealtime()

        if (!hasPermissions()) {
            finishWithError("缺少通话、录音或电话状态权限")
            return
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification("准备通话"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )

        logger?.event(
            "session_start",
            "source_requested" to sourceName,
            "stream_index" to streamIndex,
            "auto_speaker" to autoSpeaker
        )

        AppState.reset()
        AppState.update {
            it.copy(
                active = true,
                phase = "准备",
                status = "正在启动录音并拨号",
                callState = "IDLE"
            )
        }

        recorder = AudioRecorder(this).apply {
            onFrame = { db -> onAudioFrame(db) }
        }

        if (recorder?.start(sourceName) != true) {
            finishWithError("录音启动失败，音频源不可用")
            return
        }

        logger?.event(
            "recorder_started",
            "source_used" to (recorder?.usedSource ?: ""),
            "source_value" to (recorder?.usedSourceValue ?: -1)
        )

        tts = TtsPlayer(this).apply {
            stream = if (streamIndex == 0) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            init { ready ->
                handler.post { logger?.event("tts_init", "ready" to ready) }
            }
        }

        overlay = OverlayController(
            this,
            { confirmSpeaker() },
            { onNextPressed() },
            { finishSession("overlay_stop") }
        )
        val overlayShown = overlay?.show() ?: false
        overlay?.setStatus("正在拨号")
        logger?.event("overlay", "shown" to overlayShown)

        callController = CallController(this) { state -> onCallState(state) }
        runCatching { callController?.register() }
        logger?.event("default_account", "value" to (callController?.defaultAccountDescription() ?: "unknown"))

        handler.post(tick)

        val placed = runCatching {
            callController?.placeCall(intent.getStringExtra(EXTRA_NUMBER).orEmpty()) == true
        }.getOrDefault(false)

        if (!placed) {
            finishWithError("拨号失败：权限被拒绝或系统未响应")
        }
    }

    private fun onCallState(state: CallController.State) {
        logger?.event("call_state", "state" to state.name)
        AppState.update { it.copy(callState = state.name) }

        when (state) {
            CallController.State.OFFHOOK -> {
                sawCallActivity = true
                if (answeredAt == 0L) {
                    answeredAt = SystemClock.elapsedRealtime()
                    logger?.event("answered")
                    overlay?.setStatus("已接通，1.5 秒后开始播报")
                    if (autoSpeaker) enableSpeaker()
                    handler.postDelayed({ beginTurns() }, 1500)
                }
            }

            CallController.State.RINGING -> {
                sawCallActivity = true
                overlay?.setStatus("对方振铃")
            }

            CallController.State.IDLE -> {
                if (active && sawCallActivity) {
                    finishSession("call_idle")
                }
            }

            else -> Unit
        }
    }

    private fun beginTurns() {
        if (!active || turnsStarted) return

        if (tts?.isReady() != true) {
            if (ttsWaitAttempts < 10) {
                ttsWaitAttempts++
                handler.postDelayed({ beginTurns() }, 500)
            } else {
                finishWithError("TTS 初始化失败，无法发声")
            }
            return
        }

        turnsStarted = true
        questions = P0_SCRIPT.subList(1, 3)
        updatePhase("播报开场", "先做录音告知")
        overlay?.setStatus("正在播报开场")
        speakLine(P0_SCRIPT[0], "opening") { askQuestion(0) }
    }

    private fun askQuestion(index: Int) {
        if (!active || finishing) return
        if (index >= questions.size) {
            finishWithClosing()
            return
        }

        questionIndex = index
        awaitingAnswer = false
        questionStart = 0L

        AppState.update {
            it.copy(
                questionIndex = index,
                question = questions[index],
                phase = "第 ${index + 1} 问",
                status = "正在播报问题"
            )
        }
        overlay?.setQuestion(questions[index])
        overlay?.setStatus("正在播报第 ${index + 1} 个问题")

        speakLine(questions[index], "q$index") {
            awaitingAnswer = true
            questionStart = SystemClock.elapsedRealtime()
            lastVoiceAt = questionStart
            updatePhase("等待回答", "连续静音 30 秒进入下一问")
            overlay?.setStatus("等待对方回答")
        }
    }

    private fun speakLine(text: String, tag: String, onDone: () -> Unit) {
        val engine = tts
        if (engine == null) {
            onDone()
            return
        }

        speaking = true
        speakStart = SystemClock.elapsedRealtime()
        pendingDone = onDone

        engine.speak(
            text = text,
            utteranceId = tag,
            onStart = {
                handler.post {
                    if (active) logger?.event("tts_start", "tag" to tag, "chars" to text.length)
                }
            },
            onDone = {
                handler.post {
                    if (!speaking) return@post
                    speaking = false
                    pendingDone = null
                    logger?.event("tts_done", "tag" to tag)
                    onDone()
                }
            }
        )
    }

    private fun finishWithClosing() {
        if (finishing || ended || !active) return
        finishing = true
        awaitingAnswer = false
        updatePhase("结束语", "通话即将结束")
        overlay?.setStatus("播放结束语")

        if (tts?.isReady() == true) {
            speakLine(P0_SCRIPT.last(), "closing") { finishSession("completed") }
            handler.postDelayed({ if (!ended) finishSession("closing_timeout") }, 10_000)
        } else {
            finishSession("completed")
        }
    }

    private fun finishWithError(message: String) {
        logger?.event("error", "message" to message)
        AppState.update { it.copy(error = message) }
        finishSession("error", message)
    }

    private fun finishSession(reason: String, error: String? = null) {
        if (ended) return
        ended = true
        active = false
        finishing = false
        awaitingAnswer = false
        speaking = false
        pendingDone = null
        handler.removeCallbacksAndMessages(null)

        val rec = recorder
        val engine = tts
        val cc = callController
        val ui = overlay
        val log = logger

        engine?.stop()
        engine?.shutdown()
        tts = null

        val wav = rec?.stop()
        wavFile = wav
        recorder = null

        cc?.unregister()
        callController = null

        ui?.hide()
        overlay = null

        val duration = if (answeredAt > 0) {
            SystemClock.elapsedRealtime() - answeredAt
        } else {
            SystemClock.elapsedRealtime() - startedAt
        }

        log?.event(
            "session_end",
            "reason" to reason,
            "duration_ms" to duration,
            "question_index" to questionIndex
        )

        val logFile = log?.write(
            reason,
            wav,
            mapOf(
                "number_masked" to numberForLog,
                "source_used" to (rec?.usedSource ?: ""),
                "source_value" to (rec?.usedSourceValue ?: -1),
                "stream_index" to streamIndex,
                "speaker_on" to speakerOn,
                "auto_speaker" to autoSpeaker,
                "questions_asked" to questionIndex,
                "turns_started" to turnsStarted,
                "error" to error
            )
        )

        AppState.update {
            it.copy(
                active = false,
                finished = true,
                phase = "已结束",
                status = error ?: "通话结束",
                elapsedMs = duration,
                wavPath = wav?.absolutePath,
                logPath = logFile?.absolutePath,
                error = error,
                callState = "IDLE"
            )
        }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun onAudioFrame(db: Float) {
        val now = SystemClock.elapsedRealtime()

        // Do not let our own TTS pollute the noise floor or trigger the silence timer.
        // Only non-voice frames update the noise floor, so a long answer cannot raise the threshold.
        val voice = if (!speaking) {
            val detected = db > vad.thresholdDb()
            if (!detected) vad.addSample(db)
            if (detected && awaitingAnswer) lastVoiceAt = now
            detected
        } else {
            false
        }

        logger?.level(db, voice)

        if (now - lastUiLevelAt >= 150) {
            lastUiLevelAt = now
            AppState.update { it.copy(levelDb = db, isVoice = voice) }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return

            val now = SystemClock.elapsedRealtime()
            val elapsed = if (answeredAt > 0) now - answeredAt else now - startedAt
            AppState.update { it.copy(elapsedMs = elapsed) }
            overlay?.setTimer(Files.formatDuration(elapsed))

            if (answeredAt == 0L && !turnsStarted && now - startedAt > 30_000) {
                logger?.event("dial_timeout")
                finishSession("dial_timeout")
                return
            }

            if (answeredAt > 0) {
                if (!warned && elapsed >= WARN_MS) {
                    warned = true
                    logger?.event("warn_3min")
                    overlay?.setStatus("即将结束：3 分钟上限")
                }
                if (elapsed >= MAX_CALL_MS && !finishing) {
                    logger?.event("max_duration")
                    finishWithClosing()
                    return
                }
            }

            if (awaitingAnswer) {
                if (now - lastVoiceAt >= SILENCE_MS) {
                    logger?.event("silence_30s", "index" to questionIndex)
                    advance("silence_30s")
                } else if (now - questionStart >= MAX_QUESTION_MS) {
                    logger?.event("question_timeout", "index" to questionIndex)
                    advance("question_timeout")
                }
            }

            if (speaking && now - speakStart > TTS_TIMEOUT_MS) {
                speaking = false
                val callback = pendingDone
                pendingDone = null
                logger?.event("tts_timeout")
                callback?.invoke()
            }

            handler.postDelayed(this, 500)
        }
    }

    private fun advance(reason: String) {
        if (!active || finishing) return
        awaitingAnswer = false
        questionIndex += 1
        logger?.event("advance", "reason" to reason, "next_index" to questionIndex)
        askQuestion(questionIndex)
    }

    private fun onNextPressed() {
        if (!turnsStarted) {
            beginTurns()
        } else {
            advance("manual_next")
        }
    }

    private fun updatePhase(phase: String, status: String) {
        AppState.update { it.copy(phase = phase, status = status) }
        overlay?.setStatus(status)
    }

    private fun enableSpeaker() {
        val audioManager = getSystemService(AudioManager::class.java)
        var ok = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val speaker = runCatching {
                audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            }.getOrNull()
            if (speaker != null) {
                ok = runCatching { audioManager.setCommunicationDevice(speaker) }.getOrDefault(false)
            }
        }

        if (!ok) {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isSpeakerphoneOn = true
                ok = audioManager.isSpeakerphoneOn
            }
        }

        speakerOn = ok
        AppState.update { it.copy(speakerOn = ok) }
        overlay?.setSpeaker(ok)
        logger?.event("speaker_attempt", "ok" to ok)
    }

    private fun confirmSpeaker() {
        speakerOn = true
        AppState.update { it.copy(speakerOn = true) }
        overlay?.setSpeaker(true)
        logger?.event("speaker_confirmed")
    }

    private fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun maskNumber(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length <= 4) digits else "****" + digits.takeLast(4)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "P0 通话",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CallTestService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle("SilentCall P0")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "结束", stopIntent)
            .build()
    }

    override fun onDestroy() {
        if (!ended) {
            active = false
            tts?.shutdown()
            recorder?.stop()
            callController?.unregister()
            overlay?.hide()
        }
        super.onDestroy()
    }
}

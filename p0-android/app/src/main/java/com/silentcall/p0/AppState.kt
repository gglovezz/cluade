package com.silentcall.p0

import kotlinx.coroutines.flow.MutableStateFlow

data class SessionUi(
    val active: Boolean = false,
    val finished: Boolean = false,
    val phase: String = "",
    val status: String = "",
    val callState: String = "",
    val elapsedMs: Long = 0L,
    val questionIndex: Int = 0,
    val question: String = "",
    val speakerOn: Boolean = false,
    val levelDb: Float = -90f,
    val isVoice: Boolean = false,
    val sessionId: String? = null,
    val wavPath: String? = null,
    val logPath: String? = null,
    val error: String? = null
)

object AppState {
    val state = MutableStateFlow(SessionUi())

    fun update(block: (SessionUi) -> SessionUi) {
        state.value = block(state.value)
    }

    fun reset() {
        state.value = SessionUi()
    }
}

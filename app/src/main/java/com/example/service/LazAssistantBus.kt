package com.example.service

import com.example.model.BackgroundServiceState
import com.example.model.WakeServiceStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object LazAssistantBus {

    private val _state = MutableStateFlow(BackgroundServiceState())
    val state: StateFlow<BackgroundServiceState> = _state.asStateFlow()

    @Volatile
    var isForegroundUiVisible: Boolean = false

    fun updateServiceState(
        running: Boolean? = null,
        status: WakeServiceStatus? = null,
        micLevel: Float? = null,
        lastWakeWordAt: Long? = null,
        statusDetail: String? = null
    ) {
        _state.update { current ->
            current.copy(
                running = running ?: current.running,
                status = status ?: current.status,
                micLevel = micLevel ?: current.micLevel,
                lastWakeWordAt = lastWakeWordAt ?: current.lastWakeWordAt,
                statusDetail = statusDetail ?: current.statusDetail
            )
        }
    }
}

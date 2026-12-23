package com.liquidstation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AmbientRate {
    NORMAL,
    REDUCED;

    /** Idle ambient target consumed by the Ticket 5.2 Choreographer governor. */
    val idleFps: Int get() = if (this == REDUCED) 15 else 20
}

data class AmbientPowerState(
    val powerSaveMode: Boolean = false,
    val thermalRestricted: Boolean = false
) {
    val ambientRate: AmbientRate
        get() = if (powerSaveMode || thermalRestricted) AmbientRate.REDUCED else AmbientRate.NORMAL
}

/** Reactive ambient-rate hook for the Ticket 5.2 Choreographer FPS governor. */
object AmbientRateSignal {
    private val _powerState = MutableStateFlow(AmbientPowerState())
    val powerState: StateFlow<AmbientPowerState> = _powerState.asStateFlow()

    fun updatePowerSaveMode(enabled: Boolean) {
        _powerState.update { it.copy(powerSaveMode = enabled) }
    }

    fun updateThermalRestricted(restricted: Boolean) {
        _powerState.update { it.copy(thermalRestricted = restricted) }
    }
}

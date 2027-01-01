package app.skiresort3d.service

import app.skiresort3d.data.geo.UserLocation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class RecordingStatus {
    IDLE,
    RECORDING,
    PAUSED,
}

data class ActiveRecordingState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val trackId: String? = null,
    val activityType: String = "ski",
    val startedAtMs: Long = 0L,
    val elapsedSec: Long = 0L,
    val distanceM: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val currentElevationM: Double? = null,
    val pointCount: Int = 0,
    val lastLocation: UserLocation? = null,
)

object RecordingController {
    private val _state = MutableStateFlow(ActiveRecordingState())
    val state: StateFlow<ActiveRecordingState> = _state.asStateFlow()

    fun update(transform: (ActiveRecordingState) -> ActiveRecordingState) {
        _state.update(transform)
    }

    fun reset() {
        _state.value = ActiveRecordingState()
    }
}

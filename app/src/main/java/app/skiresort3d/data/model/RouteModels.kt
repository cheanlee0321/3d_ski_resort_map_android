package app.skiresort3d.data.model

import kotlinx.serialization.Serializable

@Serializable
data class RouteWaypoint(
    val id: String,
    val lat: Double,
    val lon: Double,
    val ele: Double,
    val name: String = "",
    val note: String = "",
)

data class RouteMetrics(
    val totalDistance3dM: Double,
    val ascentM: Double,
    val descentM: Double,
    val verticalDropM: Double,
    val estimatedDurationSec: Long,
)

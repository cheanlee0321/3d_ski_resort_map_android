package app.skiresort3d.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import app.skiresort3d.data.geo.UserLocation
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface LocationFetchResult {
    data class Success(val location: UserLocation) : LocationFetchResult
    data object PermissionDenied : LocationFetchResult
    data object GpsDisabled : LocationFetchResult
    data object Timeout : LocationFetchResult
    data class Error(val message: String) : LocationFetchResult
}

class LocationRepository(
    private val context: Context,
) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(): LocationFetchResult {
        if (!hasLocationPermission()) {
            return LocationFetchResult.PermissionDenied
        }
        if (!isLocationEnabled()) {
            return LocationFetchResult.GpsDisabled
        }

        val cts = CancellationTokenSource()
        return try {
            val request = CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .setDurationMillis(10_000L)
                .setMaxUpdateAgeMillis(5_000L)
                .build()

            val current: Location? = withTimeoutOrNull(12_000L) {
                try {
                    fusedClient.getCurrentLocation(request, cts.token).await()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
            }

            val resolved = current ?: run {
                // Fallback to recent lastLocation (helps emulator mock GPS & cold indoor fixes).
                val last = try {
                    fusedClient.lastLocation.await()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
                if (last != null && (System.currentTimeMillis() - last.time) <= 5 * 60 * 1000L) {
                    last
                } else {
                    null
                }
            }

            if (resolved != null) {
                LocationFetchResult.Success(resolved.toUserLocation())
            } else {
                LocationFetchResult.Timeout
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (se: SecurityException) {
            LocationFetchResult.PermissionDenied
        } catch (e: Exception) {
            LocationFetchResult.Error(e.message ?: "Location error")
        } finally {
            cts.cancel()
        }
    }

    private fun Location.toUserLocation(): UserLocation = UserLocation(
        lat = latitude,
        lon = longitude,
        ele = if (hasAltitude()) altitude else null,
        heading = if (hasBearing()) bearing else null,
        accuracy = if (hasAccuracy()) accuracy else null,
        timestampMs = if (time > 0L) time else System.currentTimeMillis(),
    )
}

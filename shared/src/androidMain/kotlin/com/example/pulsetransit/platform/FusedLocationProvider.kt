package com.example.pulsetransit.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.google.android.gms.location.LocationResult as FusedLocationResult

/** [LocationProvider] on Play Services' fused location provider. */
class FusedLocationProvider(
    context: Context,
) : LocationProvider {
    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    // Without the permission, Play services may fail the task instead of throwing, which would read
    // as "unavailable". So it is checked up front, and the SecurityException is still caught, which
    // covers it being revoked between the check and the call.
    private fun isPermitted() =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(accuracy: LocationAccuracy): LocationResult {
        if (!isPermitted()) return LocationResult.PermissionDenied
        return try {
            suspendCancellableCoroutine { continuation ->
                val cts = CancellationTokenSource()
                continuation.invokeOnCancellation { cts.cancel() }
                client
                    .getCurrentLocation(accuracy.toPriority(), cts.token)
                    .addOnSuccessListener { location ->
                        continuation.resume(
                            location?.toFix()
                                ?: LocationResult.Unavailable,
                        )
                    }.addOnFailureListener {
                        continuation.resume(LocationResult.Unavailable)
                    }
            }
        } catch (_: SecurityException) {
            LocationResult.PermissionDenied
        }
    }

    @SuppressLint("MissingPermission")
    override fun locationUpdates(
        accuracy: LocationAccuracy,
        minDistanceMeters: Float,
        intervalMillis: Long,
    ): Flow<LocationResult> =
        callbackFlow {
            if (!isPermitted()) {
                trySend(LocationResult.PermissionDenied)
                close()
                awaitClose()
                return@callbackFlow
            }
            val callback =
                object : LocationCallback() {
                    override fun onLocationResult(result: FusedLocationResult) {
                        result.lastLocation?.let { trySend(it.toFix()) }
                    }

                    override fun onLocationAvailability(availability: LocationAvailability) {
                        if (!availability.isLocationAvailable) trySend(LocationResult.Unavailable)
                    }
                }
            val request =
                LocationRequest
                    .Builder(accuracy.toPriority(), intervalMillis)
                    .setMinUpdateDistanceMeters(minDistanceMeters)
                    .build()
            try {
                client
                    .requestLocationUpdates(request, callback, Looper.getMainLooper())
                    .addOnFailureListener { trySend(LocationResult.Unavailable) }
            } catch (_: SecurityException) {
                trySend(LocationResult.PermissionDenied)
                close()
            }
            awaitClose { client.removeLocationUpdates(callback) }
        }

    private fun LocationAccuracy.toPriority() =
        when (this) {
            LocationAccuracy.PRECISE -> Priority.PRIORITY_HIGH_ACCURACY
            LocationAccuracy.APPROXIMATE -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
}

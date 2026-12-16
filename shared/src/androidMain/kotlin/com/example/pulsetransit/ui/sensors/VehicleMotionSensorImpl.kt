package com.example.pulsetransit.ui.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityRecognitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Activity Recognition (Play services): "in vehicle" from the accelerometer. Needs the physical
 * activity permission from Android 10 (a normal permission before), and Play services.
 */
class VehicleMotionSensorImpl(
    private val context: Context,
) : VehicleMotionSensor {
    private companion object {
        /** How often Play services reports, roughly; it may report less often to save battery. */
        const val DETECTION_INTERVAL_MILLIS = 5_000L

        /** How sure it must be, out of 100, that the device is in a vehicle. */
        const val MIN_CONFIDENCE = 60
        const val ACTION = "com.example.pulsetransit.VEHICLE_MOTION"
    }

    override fun access(): MotionAccess {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) return MotionAccess.UNAVAILABLE
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return MotionAccess.GRANTED
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        // Android cannot say whether it was refused: the app's own "asked" setting tells.
        return if (granted) MotionAccess.GRANTED else MotionAccess.NOT_ASKED
    }

    @SuppressLint("MissingPermission") // access() is checked first
    override fun inVehicle(): Flow<Boolean> =
        callbackFlow {
            if (access() != MotionAccess.GRANTED) {
                close()
                return@callbackFlow
            }
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        val result = ActivityRecognitionResult.extractResult(intent) ?: return
                        trySend(result.getActivityConfidence(DetectedActivity.IN_VEHICLE) >= MIN_CONFIDENCE)
                    }
                }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            // Mutable: Play services adds the result to it.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pendingIntent = PendingIntent.getBroadcast(context, 0, Intent(ACTION).setPackage(context.packageName), flags)
            val client = ActivityRecognition.getClient(context)
            try {
                client.requestActivityUpdates(DETECTION_INTERVAL_MILLIS, pendingIntent)
            } catch (e: SecurityException) {
                close(e)
            }
            awaitClose {
                try {
                    client.removeActivityUpdates(pendingIntent)
                } catch (_: SecurityException) {
                    // Revoked meanwhile: nothing left to remove.
                }
                context.unregisterReceiver(receiver)
            }
        }.distinctUntilChanged()
}

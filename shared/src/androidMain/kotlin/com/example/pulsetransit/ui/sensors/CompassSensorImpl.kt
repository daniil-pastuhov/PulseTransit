package com.example.pulsetransit.ui.sensors

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.time.Clock

/**
 * The compass on Android: the rotation vector sensor (the platform's fusion of magnetometer,
 * accelerometer and gyroscope) for where the top of the screen points, corrected to true north with
 * [GeomagneticField]. A reading counts as calibrated only while the magnetometer reports
 * [SensorManager.SENSOR_STATUS_ACCURACY_HIGH] and the rotation vector is not unreliable; its
 * accuracy is then the rotation vector's own heading estimate where the device gives one, else
 * [StopDirectionTracker.MAX_COMPASS_ACCURACY_DEGREES] (the most that is still trusted).
 *
 * The heading is that of the screen's top edge plus the phone's back, so it holds from flat on a
 * palm to upright in front of the user, and follows the display's rotation.
 */
class CompassSensorImpl(
    context: Context,
    private val clock: Clock = Clock.System,
) : CompassSensor {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    override fun headings(
        latitude: Double,
        longitude: Double,
    ): Flow<CompassReading> =
        callbackFlow {
            val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (rotationSensor == null || magnetometer == null) {
                close()
                return@callbackFlow
            }
            val now = clock.now().toEpochMilliseconds()
            val declination =
                GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, now).declination.toDouble()
            val display: Display? = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            val matrix = FloatArray(MATRIX_SIZE)
            var magnetometerAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE

            val magnetometerListener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        magnetometerAccuracy = event.accuracy
                    }

                    override fun onAccuracyChanged(
                        sensor: Sensor,
                        accuracy: Int,
                    ) {
                        magnetometerAccuracy = accuracy
                    }
                }
            val rotationListener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val values = if (event.values.size > ROTATION_VALUES) event.values.copyOf(ROTATION_VALUES) else event.values
                        SensorManager.getRotationMatrixFromVector(matrix, values)
                        val (upX, upY) = screenUp(display?.rotation ?: Surface.ROTATION_0)
                        // World east and north of the screen's top plus the phone's back (device -Z).
                        val east = matrix[0] * upX + matrix[1] * upY - matrix[2]
                        val north = matrix[3] * upX + matrix[4] * upY - matrix[5]
                        val heading = Math.toDegrees(atan2(east, north).toDouble()) + declination
                        val calibrated =
                            magnetometerAccuracy == SensorManager.SENSOR_STATUS_ACCURACY_HIGH &&
                                event.accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE &&
                                hypot(east, north) >= MIN_HORIZONTAL
                        val estimate =
                            event.values
                                .getOrNull(HEADING_ACCURACY_INDEX)
                                ?.takeIf { it >= 0 }
                                ?.let { Math.toDegrees(it.toDouble()) }
                        val accuracy = if (calibrated) estimate ?: StopDirectionTracker.MAX_COMPASS_ACCURACY_DEGREES else null
                        trySend(CompassReading(heading, accuracy, clock.now().toEpochMilliseconds()))
                    }

                    override fun onAccuracyChanged(
                        sensor: Sensor,
                        accuracy: Int,
                    ) = Unit
                }
            sensorManager.registerListener(magnetometerListener, magnetometer, SensorManager.SENSOR_DELAY_UI)
            sensorManager.registerListener(rotationListener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
            awaitClose {
                sensorManager.unregisterListener(rotationListener)
                sensorManager.unregisterListener(magnetometerListener)
            }
        }.conflate()

    /** The screen's top edge in device axes (x right, y up in the natural orientation). */
    private fun screenUp(rotation: Int): Pair<Int, Int> =
        when (rotation) {
            // The device turned a quarter anticlockwise: its right edge is now on top.
            Surface.ROTATION_90 -> 1 to 0
            Surface.ROTATION_180 -> 0 to -1
            Surface.ROTATION_270 -> -1 to 0
            else -> 0 to 1
        }

    private companion object {
        const val MATRIX_SIZE = 9
        const val ROTATION_VALUES = 4 // some devices reject the fifth value in getRotationMatrixFromVector
        const val HEADING_ACCURACY_INDEX = 4
        const val MIN_HORIZONTAL = 0.3f
    }
}

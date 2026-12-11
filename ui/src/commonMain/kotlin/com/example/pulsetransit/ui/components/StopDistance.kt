package com.example.pulsetransit.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.example.pulsetransit.theme.FjordDimens
import com.example.pulsetransit.theme.PulseIcons
import com.example.pulsetransit.ui.resources.*
import com.example.pulsetransit.ui.sensors.CompassPoint
import com.example.pulsetransit.ui.sensors.RelativeDirection
import com.example.pulsetransit.ui.sensors.StopDirection
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val FULL_TURN = 360f
private const val HALF_TURN = 180f

/**
 * A nearby stop's [distance] ("350 m", or "About 350 m") with its [direction] beside it: an arrow
 * turned towards the stop from the top of the screen while a heading is trusted, else the compass
 * point in words ("350 m north-east"), else the distance alone. A screen reader hears the direction
 * in words either way. See [com.example.pulsetransit.ui.sensors.StopDirectionTracker].
 */
@Composable
fun StopDistance(
    distance: String,
    direction: StopDirection?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    when (direction) {
        null -> Text(distance, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        is StopDirection.Toward ->
            Text(
                stringResource(Res.string.distance_toward, distance, stringResource(direction.point.label)),
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier,
            )
        is StopDirection.Arrow -> {
            val description = stopDistanceDescription(distance, direction)
            Row(
                modifier = modifier.clearAndSetSemantics { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FjordDimens.space1),
            ) {
                Text(distance, style = style, color = color, maxLines = 1)
                DirectionArrow(direction.relativeDegrees, style, color)
            }
        }
    }
}

/**
 * What a screen reader says for a stop's [distance] and [direction]: "350 m north-east", with where
 * the arrow points when one is shown ("350 m north-east, ahead to the right").
 */
@Composable
fun stopDistanceDescription(
    distance: String,
    direction: StopDirection?,
): String =
    when (direction) {
        null -> distance
        is StopDirection.Toward -> stringResource(Res.string.distance_toward, distance, stringResource(direction.point.label))
        is StopDirection.Arrow ->
            stringResource(
                Res.string.stop_direction_arrow,
                distance,
                stringResource(direction.point.label),
                stringResource(direction.relative.label),
            )
    }

/** An arrow [degrees] clockwise from straight up, turning the short way round as it changes. */
@Composable
private fun DirectionArrow(
    degrees: Int,
    style: TextStyle,
    color: Color,
) {
    // The angle is kept unwrapped, so going from 170 to -170 turns 20 degrees rather than 340.
    // Not state: it only follows [degrees], which is what recomposes this.
    val unwrapped = remember { FloatArray(1) { degrees.toFloat() } }
    unwrapped[0] += ((degrees - unwrapped[0]) % FULL_TURN + FULL_TURN + HALF_TURN) % FULL_TURN - HALF_TURN
    val angle by animateFloatAsState(unwrapped[0], label = "stopDirection")
    val size = if (style.fontSize.isSp) with(LocalDensity.current) { style.fontSize.toDp() } else FjordDimens.space4
    Icon(
        PulseIcons.ArrowUpward,
        contentDescription = null,
        tint = color,
        modifier = Modifier.size(size).rotate(angle),
    )
}

/** The compass point in words, as said after a distance: "north-east". */
val CompassPoint.label: StringResource
    get() =
        when (this) {
            CompassPoint.NORTH -> Res.string.compass_north
            CompassPoint.NORTH_EAST -> Res.string.compass_north_east
            CompassPoint.EAST -> Res.string.compass_east
            CompassPoint.SOUTH_EAST -> Res.string.compass_south_east
            CompassPoint.SOUTH -> Res.string.compass_south
            CompassPoint.SOUTH_WEST -> Res.string.compass_south_west
            CompassPoint.WEST -> Res.string.compass_west
            CompassPoint.NORTH_WEST -> Res.string.compass_north_west
        }

private val RelativeDirection.label: StringResource
    get() =
        when (this) {
            RelativeDirection.AHEAD -> Res.string.relative_ahead
            RelativeDirection.AHEAD_RIGHT -> Res.string.relative_ahead_right
            RelativeDirection.RIGHT -> Res.string.relative_right
            RelativeDirection.BEHIND_RIGHT -> Res.string.relative_behind_right
            RelativeDirection.BEHIND -> Res.string.relative_behind
            RelativeDirection.BEHIND_LEFT -> Res.string.relative_behind_left
            RelativeDirection.LEFT -> Res.string.relative_left
            RelativeDirection.AHEAD_LEFT -> Res.string.relative_ahead_left
        }

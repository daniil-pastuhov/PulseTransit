package com.example.pulsetransit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.pulsetransit.ui.resources.*
import com.example.pulsetransit.ui.sensors.RelativeDirection
import com.example.pulsetransit.ui.sensors.StopDirection
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val FULL_TURN = 360f
private const val HALF_TURN = 180f

// The arrow, in ems of the text beside it: as tall as the figures, a space's gap before it, and
// strokes as heavy as the text's own (so it matches iOS's SF Symbol, which follows the font).
private const val ARROW_BOX_EM = 0.84f
private const val ARROW_LENGTH_EM = 0.72f
private const val ARROW_HEAD_EM = 0.28f
private const val ARROW_GAP_EM = 0.26f
private const val ARROW_STROKE_REGULAR_EM = 0.095f
private const val ARROW_STROKE_PER_WEIGHT_EM = 0.00017f
private const val REGULAR_WEIGHT = 400
private const val APPEAR_SCALE = 0.4f

/**
 * A nearby stop's [distance] ("350 m", or "About 350 m") with the arrow of its [direction] beside it,
 * turned towards the stop from the top of the screen; the distance alone without one. The arrow
 * fades and grows in and out, and the width it takes or gives back is animated, so what follows the
 * distance glides rather than jumps (instantly when the system turns animations off). A screen
 * reader hears where the arrow points in words. See
 * [com.example.pulsetransit.ui.sensors.StopDirectionTracker].
 */
@Composable
fun StopDistance(
    distance: String,
    direction: StopDirection?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    // The arrow last shown, so it can turn and fade out where it was rather than snap upright.
    val last = remember { arrayOfNulls<StopDirection>(1) }
    if (direction != null) last[0] = direction
    val description = stopDistanceDescription(distance, direction)
    val em = with(LocalDensity.current) { style.fontSize.takeIf { it.isSp }?.toDp() ?: 14.dp }
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(distance, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        AnimatedVisibility(
            visible = direction != null,
            enter = fadeIn() + scaleIn(initialScale = APPEAR_SCALE) + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut() + scaleOut(targetScale = APPEAR_SCALE) + shrinkHorizontally(shrinkTowards = Alignment.Start),
        ) {
            DirectionArrow(
                degrees = last[0]?.relativeDegrees ?: 0,
                em = em,
                weight = style.fontWeight ?: FontWeight.Normal,
                color = color,
                modifier = Modifier.padding(start = em * ARROW_GAP_EM),
            )
        }
    }
}

/**
 * What a screen reader says for a stop's [distance] and [direction]: the distance, and where the
 * arrow points when one is shown ("350 m, ahead to the right").
 */
@Composable
fun stopDistanceDescription(
    distance: String,
    direction: StopDirection?,
): String = direction?.let { stringResource(Res.string.stop_direction_arrow, distance, stringResource(it.relative.label)) } ?: distance

/**
 * An arrow [degrees] clockwise from straight up, turning the short way round as it changes, drawn
 * for text of [em] at [weight].
 */
@Composable
private fun DirectionArrow(
    degrees: Int,
    em: Dp,
    weight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // The angle is kept unwrapped, so going from 170 to -170 turns 20 degrees rather than 340.
    // Not state: it only follows [degrees], which is what recomposes this.
    val unwrapped = remember { FloatArray(1) { degrees.toFloat() } }
    unwrapped[0] += ((degrees - unwrapped[0]) % FULL_TURN + FULL_TURN + HALF_TURN) % FULL_TURN - HALF_TURN
    val angle by animateFloatAsState(unwrapped[0], label = "stopDirection")
    val strokeEm = ARROW_STROKE_REGULAR_EM + (weight.weight - REGULAR_WEIGHT) * ARROW_STROKE_PER_WEIGHT_EM
    Canvas(modifier.size(em * ARROW_BOX_EM)) {
        val unit = em.toPx()
        val stroke = unit * strokeEm
        val half = unit * ARROW_LENGTH_EM / 2
        val head = unit * ARROW_HEAD_EM
        val c = center
        rotate(angle) {
            val tip = Offset(c.x, c.y - half)
            val path =
                Path().apply {
                    moveTo(c.x, c.y + half)
                    lineTo(tip.x, tip.y)
                    moveTo(tip.x - head, tip.y + head)
                    lineTo(tip.x, tip.y)
                    lineTo(tip.x + head, tip.y + head)
                }
            drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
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

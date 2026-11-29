package kg.ev3pult

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Круглый джойстик. Сообщает x (вправо) и y (вперёд) от -1 до 1.
 * Когда палец отпускают, ручка возвращается в центр и приходит (0, 0).
 */
@Composable
fun Joystick(
    modifier: Modifier = Modifier,
    onMove: (x: Float, y: Float) -> Unit,
) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    val currentOnMove by rememberUpdatedState(onMove)

    val baseColor = MaterialTheme.colorScheme.surfaceVariant
    val lineColor = MaterialTheme.colorScheme.outline
    val knobColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier
            .aspectRatio(1f)
            .pointerInput(Unit) {
                fun moveTo(position: Offset) {
                    val radius = min(size.width, size.height) / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    var v = (position - center) / radius
                    val length = v.getDistance()
                    if (length > 1f) v /= length
                    knob = v
                    currentOnMove(v.x, -v.y) // на экране y растёт вниз, а нам «вперёд» = вверх
                }

                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    moveTo(down.position)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            moveTo(change.position)
                        }
                    } finally {
                        knob = Offset.Zero
                        currentOnMove(0f, 0f)
                    }
                }
            },
    ) {
        val r = size.minDimension / 2f
        val thin = 1.dp.toPx()

        drawCircle(baseColor, radius = r)
        drawCircle(lineColor, radius = r - thin, style = Stroke(width = 2 * thin))
        drawLine(lineColor.copy(alpha = 0.35f), Offset(center.x, center.y - r), Offset(center.x, center.y + r), thin)
        drawLine(lineColor.copy(alpha = 0.35f), Offset(center.x - r, center.y), Offset(center.x + r, center.y), thin)

        val knobRadius = r * 0.3f
        drawCircle(knobColor, radius = knobRadius, center = center + knob * (r - knobRadius))
    }
}

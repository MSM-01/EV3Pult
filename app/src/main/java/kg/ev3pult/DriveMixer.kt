package kg.ev3pult

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Положение джойстика: x — вправо, y — вперёд, оба от -1 до 1. */
data class Stick(val x: Float, val y: Float) {
    companion object {
        val CENTER = Stick(0f, 0f)
    }
}

/** Превращает положение джойстика в скорости левого и правого мотора (как у танка). */
object DriveMixer {

    /** Мёртвая зона в центре, чтобы робот не дёргался от лёгкого касания. */
    private const val DEAD_ZONE = 0.1f

    fun mix(stick: Stick, maxSpeed: Int, inverted: Boolean): Pair<Int, Int> {
        if (hypot(stick.x, stick.y) < DEAD_ZONE) return 0 to 0

        var left = stick.y + stick.x
        var right = stick.y - stick.x

        // Не даём выйти за 100 %, сохраняя соотношение скоростей
        val biggest = maxOf(abs(left), abs(right))
        if (biggest > 1f) {
            left /= biggest
            right /= biggest
        }

        val k = if (inverted) -maxSpeed else maxSpeed
        return (left * k).roundToInt().coerceIn(-100, 100) to
            (right * k).roundToInt().coerceIn(-100, 100)
    }
}

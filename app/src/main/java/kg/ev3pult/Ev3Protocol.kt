package kg.ev3pult

import java.io.ByteArrayOutputStream

/**
 * «Прямые команды» (direct commands) LEGO EV3.
 *
 * Стандартная прошивка EV3 понимает их по Bluetooth сама,
 * поэтому на блок не нужно ставить никаких программ.
 *
 * Формат пакета:
 *   [длина: 2 байта LE] [номер сообщения: 2 байта LE] [тип: 0x80 = без ответа]
 *   [память: 2 байта] [опкоды с параметрами...]
 */
object Ev3Protocol {

    const val PORT_A = 0x01
    const val PORT_B = 0x02
    const val PORT_C = 0x04
    const val PORT_D = 0x08
    const val ALL_PORTS = PORT_A or PORT_B or PORT_C or PORT_D

    private const val DIRECT_COMMAND_NO_REPLY = 0x80

    private const val OP_OUTPUT_STOP = 0xA3
    private const val OP_OUTPUT_SPEED = 0xA5
    private const val OP_OUTPUT_START = 0xA6

    private const val LAYER = 0 // 0 = этот блок (не цепочка из нескольких EV3)

    private var counter = 0

    /** Задать скорость двум моторам (-100..100 %) и запустить их. */
    fun drive(leftPort: Int, leftSpeed: Int, rightPort: Int, rightSpeed: Int): ByteArray {
        val ops = Ops()
            .op(OP_OUTPUT_SPEED).lc0(LAYER).lc0(leftPort).lc1(leftSpeed.coerceIn(-100, 100))
            .op(OP_OUTPUT_SPEED).lc0(LAYER).lc0(rightPort).lc1(rightSpeed.coerceIn(-100, 100))
            .op(OP_OUTPUT_START).lc0(LAYER).lc0(leftPort or rightPort)
        return packet(ops.bytes())
    }

    /** Остановить моторы. brake = true — резко с торможением, false — накатом. */
    fun stop(ports: Int, brake: Boolean = true): ByteArray {
        val ops = Ops()
            .op(OP_OUTPUT_STOP).lc0(LAYER).lc0(ports).lc0(if (brake) 1 else 0)
        return packet(ops.bytes())
    }

    @Synchronized
    private fun packet(ops: ByteArray): ByteArray {
        val number = counter
        counter = (counter + 1) and 0xFFFF

        val bodyLength = 2 + 1 + 2 + ops.size // номер + тип + память + опкоды
        val out = ByteArray(2 + bodyLength)
        out[0] = (bodyLength and 0xFF).toByte()
        out[1] = ((bodyLength shr 8) and 0xFF).toByte()
        out[2] = (number and 0xFF).toByte()
        out[3] = ((number shr 8) and 0xFF).toByte()
        out[4] = DIRECT_COMMAND_NO_REPLY.toByte()
        out[5] = 0 // глобальная память не нужна — ответа не ждём
        out[6] = 0 // локальная память не нужна
        ops.copyInto(out, destinationOffset = 7)
        return out
    }

    /** Помощник для записи опкодов и параметров в формате EV3. */
    private class Ops {
        private val buffer = ByteArrayOutputStream()

        fun op(code: Int) = apply { buffer.write(code) }

        /** Короткая константа LC0: одно число от -31 до 31 в одном байте. */
        fun lc0(value: Int) = apply {
            require(value in -31..31) { "LC0 вне диапазона: $value" }
            buffer.write(value and 0x3F)
        }

        /** Константа LC1: префикс 0x81 и ещё один байт (-127..127). */
        fun lc1(value: Int) = apply {
            require(value in -127..127) { "LC1 вне диапазона: $value" }
            buffer.write(0x81)
            buffer.write(value and 0xFF)
        }

        fun bytes(): ByteArray = buffer.toByteArray()
    }
}

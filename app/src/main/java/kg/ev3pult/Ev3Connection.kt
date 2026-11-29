package kg.ev3pult

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** Bluetooth-соединение с блоком EV3 (последовательный порт SPP). */
class Ev3Connection private constructor(private val socket: BluetoothSocket) {

    private val output: OutputStream = socket.outputStream

    @Synchronized
    @Throws(IOException::class)
    fun send(packet: ByteArray) {
        output.write(packet)
        output.flush()
    }

    fun close() {
        try {
            socket.close()
        } catch (ignored: IOException) {
        }
    }

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Подключиться к EV3. Вызов блокирующий — запускать только в фоне. */
        @SuppressLint("MissingPermission")
        @Throws(IOException::class)
        fun connect(device: BluetoothDevice): Ev3Connection {
            val first = device.createRfcommSocketToServiceRecord(SPP_UUID)
            try {
                first.connect()
                return Ev3Connection(first)
            } catch (error: IOException) {
                try {
                    first.close()
                } catch (ignored: IOException) {
                }
                // Запасной способ: на некоторых телефонах EV3 подключается только через канал 1
                var fallback: BluetoothSocket? = null
                try {
                    val method = device.javaClass.getMethod("createRfcommSocket", Int::class.java)
                    fallback = method.invoke(device, 1) as BluetoothSocket
                    fallback.connect()
                    return Ev3Connection(fallback)
                } catch (ignored: Exception) {
                    try {
                        fallback?.close()
                    } catch (ignored: IOException) {
                    }
                    throw error
                }
            }
        }
    }
}

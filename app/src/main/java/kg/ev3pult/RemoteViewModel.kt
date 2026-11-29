package kg.ev3pult

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.concurrent.thread

enum class BtProblem { NO_ADAPTER, NO_PERMISSION, DISABLED }

sealed interface ConnState {
    data object Disconnected : ConnState
    data class Connecting(val name: String) : ConnState
    data class Connected(val name: String) : ConnState
}

data class PairedDevice(val name: String, val address: String)

data class DriveSettings(
    val leftPort: Int = Ev3Protocol.PORT_B,
    val rightPort: Int = Ev3Protocol.PORT_C,
    val inverted: Boolean = false,
    val maxSpeed: Int = 70,
)

class RemoteViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("ev3pult", Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? =
        app.getSystemService(BluetoothManager::class.java)?.adapter

    private val _btProblem = MutableStateFlow<BtProblem?>(null)
    val btProblem: StateFlow<BtProblem?> = _btProblem.asStateFlow()

    private val _devices = MutableStateFlow<List<PairedDevice>>(emptyList())
    val devices: StateFlow<List<PairedDevice>> = _devices.asStateFlow()

    private val _state = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<DriveSettings> = _settings.asStateFlow()

    /** Текущие скорости моторов (левый, правый) — для показа на экране. */
    private val _motorSpeeds = MutableStateFlow(0 to 0)
    val motorSpeeds: StateFlow<Pair<Int, Int>> = _motorSpeeds.asStateFlow()

    private val stick = MutableStateFlow(Stick.CENTER)

    @Volatile
    private var connection: Ev3Connection? = null
    private var connectionJob: Job? = null

    // ---------- Bluetooth и список устройств ----------

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                getApplication<Application>(),
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun refreshDevices() {
        val a = adapter
        val problem = when {
            a == null -> BtProblem.NO_ADAPTER
            !hasPermission() -> BtProblem.NO_PERMISSION
            !a.isEnabled -> BtProblem.DISABLED
            else -> null
        }
        _btProblem.value = problem
        if (problem != null || a == null) {
            _devices.value = emptyList()
            return
        }
        _devices.value = try {
            a.bondedDevices.orEmpty()
                .map { PairedDevice(it.name ?: it.address, it.address) }
                .sortedByDescending { it.name.contains("EV3", ignoreCase = true) }
        } catch (ignored: SecurityException) {
            _btProblem.value = BtProblem.NO_PERMISSION
            emptyList()
        }
    }

    // ---------- Подключение ----------

    fun connect(device: PairedDevice) {
        if (_state.value != ConnState.Disconnected) return
        val a = adapter ?: return
        _message.value = null
        _state.value = ConnState.Connecting(device.name)

        connectionJob = viewModelScope.launch(Dispatchers.IO) {
            val conn = try {
                Ev3Connection.connect(a.getRemoteDevice(device.address))
            } catch (ignored: Exception) {
                if (isActive) {
                    _state.value = ConnState.Disconnected
                    _message.value = "Не удалось подключиться к «${device.name}». " +
                        "Проверь, что EV3 включён и на нём включён Bluetooth."
                }
                return@launch
            }
            if (!isActive) { // пока подключались, нажали «Отмена»
                conn.close()
                return@launch
            }

            connection = conn
            stick.value = Stick.CENTER
            _state.value = ConnState.Connected(device.name)

            try {
                driveLoop(conn)
            } catch (ignored: IOException) {
                if (connection === conn) {
                    connection = null
                    conn.close()
                    _motorSpeeds.value = 0 to 0
                    _state.value = ConnState.Disconnected
                    _message.value = "Связь с EV3 потеряна. Подключись заново."
                }
            }
        }
    }

    fun disconnect() {
        val job = connectionJob
        val conn = connection
        connectionJob = null
        connection = null
        _motorSpeeds.value = 0 to 0
        _state.value = ConnState.Disconnected

        // В фоне: дождаться, пока цикл отправки закончится, и только потом остановить моторы,
        // чтобы последней командой роботу точно ушёл «стоп».
        thread(name = "ev3-disconnect") {
            runBlocking { job?.cancelAndJoin() }
            if (conn != null) {
                try {
                    conn.send(Ev3Protocol.stop(Ev3Protocol.ALL_PORTS))
                } catch (ignored: IOException) {
                }
                conn.close()
            }
        }
    }

    /**
     * Каждые 40 мс берём положение джойстика и отправляем команду,
     * только если скорости изменились.
     */
    private suspend fun driveLoop(conn: Ev3Connection) {
        var lastLeft = 0
        var lastRight = 0
        var lastPorts = 0
        var stopped = true

        conn.send(Ev3Protocol.stop(Ev3Protocol.ALL_PORTS))

        while (currentCoroutineContext().isActive && connection === conn) {
            val cfg = _settings.value
            val ports = cfg.leftPort or cfg.rightPort
            val (left, right) = DriveMixer.mix(stick.value, cfg.maxSpeed, cfg.inverted)

            // Сменили порты на ходу — сначала глушим старые моторы
            if (ports != lastPorts && !stopped) {
                conn.send(Ev3Protocol.stop(lastPorts))
                stopped = true
            }

            if (left == 0 && right == 0) {
                if (!stopped) {
                    conn.send(Ev3Protocol.stop(ports))
                    stopped = true
                }
            } else if (stopped || left != lastLeft || right != lastRight) {
                conn.send(Ev3Protocol.drive(cfg.leftPort, left, cfg.rightPort, right))
                stopped = false
            }

            lastLeft = left
            lastRight = right
            lastPorts = ports
            _motorSpeeds.value = left to right
            delay(SEND_PERIOD_MS)
        }
    }

    // ---------- Управление ----------

    fun moveStick(x: Float, y: Float) {
        stick.value = Stick(x, y)
    }

    fun emergencyStop() {
        stick.value = Stick.CENTER
    }

    // ---------- Настройки (сохраняются между запусками) ----------

    fun setLeftPort(port: Int) = updateSettings { s ->
        if (port == s.rightPort) s.copy(leftPort = port, rightPort = s.leftPort) else s.copy(leftPort = port)
    }

    fun setRightPort(port: Int) = updateSettings { s ->
        if (port == s.leftPort) s.copy(rightPort = port, leftPort = s.rightPort) else s.copy(rightPort = port)
    }

    fun setInverted(inverted: Boolean) = updateSettings { it.copy(inverted = inverted) }

    fun setMaxSpeed(speed: Int) = updateSettings { it.copy(maxSpeed = speed.coerceIn(10, 100)) }

    private fun updateSettings(change: (DriveSettings) -> DriveSettings) {
        _settings.update(change)
        val s = _settings.value
        prefs.edit()
            .putInt(KEY_LEFT, s.leftPort)
            .putInt(KEY_RIGHT, s.rightPort)
            .putBoolean(KEY_INVERTED, s.inverted)
            .putInt(KEY_SPEED, s.maxSpeed)
            .apply()
    }

    private fun loadSettings(): DriveSettings {
        val defaults = DriveSettings()
        return DriveSettings(
            leftPort = prefs.getInt(KEY_LEFT, defaults.leftPort),
            rightPort = prefs.getInt(KEY_RIGHT, defaults.rightPort),
            inverted = prefs.getBoolean(KEY_INVERTED, defaults.inverted),
            maxSpeed = prefs.getInt(KEY_SPEED, defaults.maxSpeed),
        )
    }

    override fun onCleared() {
        disconnect()
    }

    private companion object {
        const val SEND_PERIOD_MS = 40L
        const val KEY_LEFT = "left_port"
        const val KEY_RIGHT = "right_port"
        const val KEY_INVERTED = "inverted"
        const val KEY_SPEED = "max_speed"
    }
}

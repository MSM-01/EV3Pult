package kg.ev3pult

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val PORTS = listOf(
    "A" to Ev3Protocol.PORT_A,
    "B" to Ev3Protocol.PORT_B,
    "C" to Ev3Protocol.PORT_C,
    "D" to Ev3Protocol.PORT_D,
)

@Composable
fun Ev3PultApp(
    vm: RemoteViewModel,
    onRequestPermission: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val message by vm.message.collectAsState()
    val devices by vm.devices.collectAsState()
    val problem by vm.btProblem.collectAsState()

    Scaffold { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            when (val s = state) {
                ConnState.Disconnected -> DevicesScreen(
                    devices = devices,
                    problem = problem,
                    message = message,
                    onConnect = vm::connect,
                    onRefresh = vm::refreshDevices,
                    onRequestPermission = onRequestPermission,
                    onEnableBluetooth = onEnableBluetooth,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                )

                is ConnState.Connecting -> ConnectingScreen(name = s.name, onCancel = vm::disconnect)

                is ConnState.Connected -> ControlScreen(vm = vm, name = s.name)
            }
        }
    }
}

// ---------------- Экран 1: выбор EV3 ----------------

@Composable
private fun DevicesScreen(
    devices: List<PairedDevice>,
    problem: BtProblem?,
    message: String?,
    onConnect: (PairedDevice) -> Unit,
    onRefresh: () -> Unit,
    onRequestPermission: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("EV3 Пульт", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        if (message != null) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    message,
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }

        when (problem) {
            BtProblem.NO_ADAPTER -> Text("На этом телефоне нет Bluetooth — управлять EV3 не получится.")

            BtProblem.NO_PERMISSION -> {
                Text("Чтобы найти EV3, приложению нужно разрешение «Устройства поблизости».")
                Button(onClick = onRequestPermission) { Text("Разрешить") }
                TextButton(onClick = onOpenAppSettings) { Text("Окно не появляется? Открыть настройки приложения") }
            }

            BtProblem.DISABLED -> {
                Text("Bluetooth на телефоне выключен.")
                Button(onClick = onEnableBluetooth) { Text("Включить Bluetooth") }
            }

            null -> {
                Text("Выбери свой EV3:", style = MaterialTheme.typography.titleMedium)
                if (devices.isEmpty()) {
                    Text("Нет сопряжённых устройств.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(devices, key = { it.address }) { device ->
                        Card(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onConnect(device) },
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(device.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    device.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(
                    "Нет EV3 в списке? На блоке: Settings → Bluetooth → включи Bluetooth и Visibility. " +
                        "Потом соедини его с телефоном в настройках Bluetooth (код 1234).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenBluetoothSettings) { Text("Настройки Bluetooth") }
                    OutlinedButton(onClick = onRefresh) { Text("Обновить") }
                }
            }
        }
    }
}

// ---------------- Экран 2: подключение ----------------

@Composable
private fun ConnectingScreen(name: String, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator()
        Text("Подключаюсь к «$name»…", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onCancel) { Text("Отмена") }
    }
}

// ---------------- Экран 3: пульт ----------------

@Composable
private fun ControlScreen(vm: RemoteViewModel, name: String) {
    val settings by vm.settings.collectAsState()
    val speeds by vm.motorSpeeds.collectAsState()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    // Пока подключены — экран не гаснет, а «Назад» отключает робота
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = vm::disconnect)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Подключено", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = vm::disconnect) { Text("Отключить") }
        }

        Joystick(
            Modifier
                .fillMaxWidth(0.85f)
                .widthIn(max = 360.dp),
            onMove = vm::moveStick,
        )

        Text(
            "Левый мотор: ${speeds.first}%    Правый мотор: ${speeds.second}%",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Button(
            onClick = vm::emergencyStop,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) {
            Text("СТОП", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }

        Column(Modifier.fillMaxWidth()) {
            Text("Максимальная скорость: ${settings.maxSpeed}%")
            Slider(
                value = settings.maxSpeed.toFloat(),
                onValueChange = { vm.setMaxSpeed(it.roundToInt()) },
                valueRange = 10f..100f,
                steps = 8,
            )
        }

        HorizontalDivider()

        TextButton(onClick = { showSettings = !showSettings }) {
            Text(if (showSettings) "Скрыть настройки моторов" else "Настройки моторов")
        }

        if (showSettings) {
            PortSelector("Левый мотор", settings.leftPort, vm::setLeftPort)
            PortSelector("Правый мотор", settings.rightPort, vm::setRightPort)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Моторы стоят наоборот")
                    Text(
                        "Включи, если робот едет назад, когда тянешь вперёд",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.inverted, onCheckedChange = vm::setInverted)
            }
            Text(
                "Если робот поворачивает не в ту сторону — поменяй левый и правый порты местами.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PortSelector(title: String, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PORTS.forEach { (label, port) ->
                if (port == selected) {
                    Button(onClick = { onSelect(port) }) { Text(label) }
                } else {
                    OutlinedButton(onClick = { onSelect(port) }) { Text(label) }
                }
            }
        }
    }
}

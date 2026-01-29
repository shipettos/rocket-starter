package com.example.rocketstarter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.example.rocketstarter.ui.theme.RocketStarterTheme

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement

import android.bluetooth.*
import android.bluetooth.le.*
import android.util.Log
import java.util.UUID

import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background


data class Found(val device: BluetoothDevice, val name: String?, val address: String)


class MainActivity : ComponentActivity() {
    private val requestBtPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
            // απλά συνεχίζουμε – θα ελέγξουμε αν δόθηκαν
        }

    private fun ensureBlePermissions() {
        val needed = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_SCAN
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_SCAN
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_CONNECT
        }

        if (needed.isNotEmpty()) {
            requestBtPermissions.launch(needed.toTypedArray())
        }
    }

    private val SERVICE_UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")
    private val CHAR_UUID    = UUID.fromString("0000FFE1-0000-1000-8000-00805F9B34FB")
    private val CCCD_UUID    = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private lateinit var btAdapter: BluetoothAdapter
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null

    @SuppressLint("MissingPermission")
    private fun enableNotify(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(ch, true)
        val cccd = ch.getDescriptor(CCCD_UUID)
        if (cccd != null) {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }
    }
    @SuppressLint("MissingPermission")
    private fun connect(
        device: BluetoothDevice,
        onConnected: (connectedName: String) -> Unit,
        onLog: (String) -> Unit
    ) {
        gatt = device.connectGatt(this, false, object : BluetoothGattCallback() {

            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    writeChar = null
                    onLog("Disconnected")
                    onConnected("None")
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                val service = g.getService(SERVICE_UUID)
                val ch = service?.getCharacteristic(CHAR_UUID)
                if (ch != null) {
                    writeChar = ch
                    enableNotify(g, ch) // <-- εδώ
                    val name = device.address // safe (χωρίς permission warning)
                    onLog("Connected OK")
                    onConnected(name)
                } else {
                    onLog("ERR: FFE0/FFE1 not found")
                }
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == CHAR_UUID) {
                    val msg = characteristic.value?.toString(Charsets.UTF_8) ?: ""
                    onLog(msg)
                }
            }
        })
    }


    @SuppressLint("MissingPermission")
    private fun send(text: String) {
        val ch = writeChar ?: return
        ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        ch.value = text.toByteArray(Charsets.UTF_8)
        gatt?.writeCharacteristic(ch)
    }

    @SuppressLint("MissingPermission")
    private fun startScan(onFound: (ScanResult) -> Unit) {
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                onFound(result)
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner?.startScan(null, settings, callback)

        // προαιρετικά: σταμάτα μετά από 6s
        window.decorView.postDelayed({ scanner?.stopScan(callback) }, 6000)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val btManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        btAdapter = btManager.adapter
        scanner = btAdapter.bluetoothLeScanner

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureBlePermissions()
        setContent {
            var connected by remember { mutableStateOf(false) }
            var connectedTo by remember { mutableStateOf("None") }

            // devices list (βάζε BluetoothDevice ή δικό σου wrapper)
            var devices by remember { mutableStateOf(listOf<Found>()) }


            // logger: κρατάμε τελευταία N γραμμές
            var logs by remember { mutableStateOf(listOf<String>()) }

            fun addLog(line: String) {
                logs = (logs + line).takeLast(200)
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF2B2B2B))
                    .padding(50.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // TOP AREA
                Column {
                    Text(
                        text = "Connected to: $connectedTo",
                        fontSize = 18.sp,
                        color = Color.White,
                    )


                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            devices = emptyList()
                            addLog("Scanning...")
                            startScan { r ->
                                val fd = Found(r.device, r.scanRecord?.deviceName, r.device.address)
                                if (devices.none { it.address == fd.address }) devices = devices + fd
                            }
                        }) {
                            Text("Scan")
                        }
                    }

                    if (connected) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                            horizontalArrangement = Arrangement.Center

                        ) {
                            Button(
                                onClick = {
                                    send("FLY\n")
                                    addLog(">> FLY")
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Red
                                ),
                                modifier = Modifier
                                    .fillMaxWidth(0.8f)
                                    .height(90.dp)
                            ) {
                                Text(
                                    text = "LAUNCH",
                                    fontSize = 28.sp
                                )
                            }
                        }
                    }


                    Spacer(Modifier.height(12.dp))

                    // DEVICE LIST (κρύβεται όταν connected)
                    if (!connected) {
                        devices.forEach { d ->
//                            val shown = "${d.name ?: "Unknown"} (${d.address})"
                            val shown = "${d.name ?: "Unknown"}"
                            Button(
                                onClick = {

                                    addLog("Connecting to ${shown}...")
                                    connect(
                                        device = d.device,
                                        onConnected = { name ->
                                            connectedTo = shown
                                            connected = (name != "None")
                                        },
                                        onLog = { line -> addLog(line) }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(shown) // safe
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }

                // BOTTOM LOGGER
                Column {
                    Text(
                        "Logger",
                        fontSize = 16.sp,
                        color = Color.White,
                        )
                    Spacer(Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline)
                            .background(Color(0xFFFFFFFF))
                            .padding(8.dp)
                    ) {
                        val scroll = rememberScrollState()
                        Text(
                            text = logs.joinToString("\n"),
                            modifier = Modifier.verticalScroll(scroll),
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }

    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    RocketStarterTheme {
        Greeting("Android")
    }
}

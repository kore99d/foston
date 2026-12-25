package com.oficina.patinetetool.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.oficina.patinetetool.data.ScooterProtocolProfile
import com.oficina.patinetetool.data.bytesToHex
import java.util.UUID

data class DiscoveredDevice(val name: String, val address: String, val device: BluetoothDevice)

data class DiscoveredChar(
    val serviceUuid: UUID,
    val charUuid: UUID,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canNotify: Boolean
)

data class LogEntry(val direction: String, val text: String) // direction: "TX" ou "RX"

@SuppressLint("MissingPermission")
class BleManager(private val context: Context) {

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null

    val discovered = mutableStateListOf<DiscoveredDevice>()
    val connectionState = mutableStateOf("Desconectado")
    val lastStatusBytes = mutableStateOf<ByteArray?>(null)

    // --- Modo explorador genérico (funciona com qualquer marca/controladora) ---
    val exploredChars = mutableStateListOf<DiscoveredChar>()
    val rawLog = mutableStateListOf<LogEntry>()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device
            val name = dev.name ?: result.scanRecord?.deviceName ?: "Dispositivo sem nome"
            if (discovered.none { it.address == dev.address }) {
                discovered.add(DiscoveredDevice(name, dev.address, dev))
            }
        }
    }

    fun startScan() {
        discovered.clear()
        scanner = adapter?.bluetoothLeScanner
        scanner?.startScan(scanCallback)
    }

    fun stopScan() {
        scanner?.stopScan(scanCallback)
    }

    /** Conecta usando um perfil conhecido (já sabe UUIDs e comandos). */
    fun connect(device: BluetoothDevice, profile: ScooterProtocolProfile) {
        connectionState.value = "Conectando..."
        gatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                handleConnectionState(newState)
                if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                val service = g.getService(profile.serviceUuid)
                writeChar = service?.getCharacteristic(profile.writeCharUuid)
                enableNotify(g, service?.getCharacteristic(profile.notifyCharUuid))
                if (writeChar == null) {
                    connectionState.value =
                        "Conectado, mas UUID do perfil '${profile.displayName}' não bateu. Use o Explorador BLE para descobrir os UUIDs certos."
                }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                lastStatusBytes.value = c.value
                rawLog.add(0, LogEntry("RX", bytesToHex(c.value ?: ByteArray(0))))
            }
        })
    }

    /** Conecta em modo exploração: não assume nada, só descobre tudo. */
    fun connectForExploration(device: BluetoothDevice) {
        connectionState.value = "Conectando (modo exploração)..."
        exploredChars.clear()
        rawLog.clear()
        gatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                handleConnectionState(newState)
                if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                exploredChars.clear()
                for (service in g.services) {
                    for (c in service.characteristics) {
                        val props = c.properties
                        exploredChars.add(
                            DiscoveredChar(
                                serviceUuid = service.uuid,
                                charUuid = c.uuid,
                                canRead = props and BluetoothGattCharacteristic.PROPERTY_READ != 0,
                                canWrite = props and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                                        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0,
                                canNotify = props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                            )
                        )
                        if (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                            enableNotify(g, c)
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                rawLog.add(0, LogEntry("RX  [${c.uuid}]", bytesToHex(c.value ?: ByteArray(0))))
            }

            override fun onCharacteristicRead(
                g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int
            ) {
                rawLog.add(0, LogEntry("READ [${c.uuid}]", bytesToHex(c.value ?: ByteArray(0))))
            }
        })
    }

    private fun handleConnectionState(newState: Int) {
        connectionState.value = if (newState == BluetoothProfile.STATE_CONNECTED)
            "Conectado" else "Desconectado"
    }

    private fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic?) {
        if (c == null) return
        g.setCharacteristicNotification(c, true)
        val cccd = c.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
        cccd?.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        cccd?.let { g.writeDescriptor(it) }
    }

    fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    /** Envio usando o perfil conhecido (telas normais do app). */
    fun sendCommand(bytes: ByteArray) {
        val g = gatt ?: return
        val c = writeChar ?: return
        writeRaw(g, c, bytes)
    }

    /** Envio manual no modo exploração: escolhe serviço/característica na hora. */
    fun sendRawTo(serviceUuid: UUID, charUuid: UUID, bytes: ByteArray) {
        val g = gatt ?: return
        val c = g.getService(serviceUuid)?.getCharacteristic(charUuid) ?: return
        writeRaw(g, c, bytes)
        rawLog.add(0, LogEntry("TX  [$charUuid]", bytesToHex(bytes)))
    }

    fun readFrom(serviceUuid: UUID, charUuid: UUID) {
        val g = gatt ?: return
        val c = g.getService(serviceUuid)?.getCharacteristic(charUuid) ?: return
        g.readCharacteristic(c)
    }

    private fun writeRaw(g: BluetoothGatt, c: BluetoothGattCharacteristic, bytes: ByteArray) {
        c.value = bytes
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        g.writeCharacteristic(c)
    }
}

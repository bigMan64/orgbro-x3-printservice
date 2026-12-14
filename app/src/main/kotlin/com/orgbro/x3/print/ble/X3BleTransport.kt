package com.orgbro.x3.print.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import com.orgbro.print.core.BleUuids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class GattException(message: String) : Exception(message)

class GattConnection(
    val gatt: BluetoothGatt,
    val mtu: Int,
    val writeCharacteristic: BluetoothGattCharacteristic,
    internal val writeAcks: Channel<Int>
)

@SuppressLint("MissingPermission")
class X3BleTransport(private val context: Context) {

    private val connecting = AtomicBoolean(false)

    suspend fun connect(device: BluetoothDevice, maxAttempts: Int = 3): GattConnection =
        withContext(Dispatchers.IO) {
            check(connecting.compareAndSet(false, true)) { "transport already in use" }
            try {
                var lastError: GattException? = null
                repeat(maxAttempts) { attempt ->
                    try {
                        if (attempt > 0) delay(RETRY_BACKOFF_MS * (1L shl attempt))
                        return@withContext connectOnce(device)
                    } catch (e: GattException) {
                        lastError = e
                    }
                }
                throw lastError ?: GattException("connection failed")
            } finally {
                connecting.set(false)
            }
        }

    @Suppress("MissingPermission")
    private suspend fun connectOnce(device: BluetoothDevice): GattConnection {
        val stateSignal = CompletableDeferred<Int>()
        val mtuSignal = CompletableDeferred<Int>()
        val servicesSignal = CompletableDeferred<List<BluetoothGattService>>()
        val writeAcks = Channel<Int>(Channel.UNLIMITED)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> stateSignal.complete(BluetoothGatt.GATT_SUCCESS)
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        stateSignal.complete(BluetoothGatt.GATT_FAILURE)
                        servicesSignal.completeExceptionally(
                            GattException("disconnected during service discovery (status=$status)")
                        )
                    }
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                mtuSignal.complete(if (status == BluetoothGatt.GATT_SUCCESS) mtu else DEFAULT_MTU)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    servicesSignal.complete(gatt.services)
                } else {
                    servicesSignal.completeExceptionally(
                        GattException("service discovery failed (status=$status)")
                    )
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                writeAcks.trySend(status)
            }
        }

        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw GattException("connectGatt returned null for ${device.address}")

        try {
            return withTimeout(CONNECT_TIMEOUT_MS) {
                val status = stateSignal.await()
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    throw GattException("connection failed (status=$status)")
                }
                if (!gatt.requestMtu(REQUESTED_MTU)) {
                    mtuSignal.complete(DEFAULT_MTU)
                }
                val mtu = mtuSignal.await()
                if (!gatt.discoverServices()) {
                    throw GattException("discoverServices rejected")
                }
                val services = servicesSignal.await()
                val characteristic = findWriteCharacteristic(services)
                    ?: throw GattException(
                        "no writable characteristic found (candidates: ${BleUuids.WRITE_CANDIDATES})"
                    )
                GattConnection(gatt, mtu, characteristic, writeAcks)
            }
        } catch (e: Exception) {
            runCatching { gatt.close() }
            throw e
        }
    }

    fun findWriteCharacteristic(services: List<BluetoothGattService>): BluetoothGattCharacteristic? {
        for (candidate in BleUuids.WRITE_CANDIDATES) {
            val serviceUuid = UUID.fromString(
                if (candidate == BleUuids.PRINTER_WRITE_CHAR) BleUuids.PRINTER_SERVICE
                else BleUuids.NUS_SERVICE
            )
            val service = services.firstOrNull { it.uuid == serviceUuid } ?: continue
            val characteristic = service.getCharacteristic(UUID.fromString(candidate)) ?: continue
            val writable =
                characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 ||
                    characteristic.properties and
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
            if (writable) return characteristic
        }
        return null
    }

    @Suppress("MissingPermission")
    suspend fun writeChunks(connection: GattConnection, chunks: List<ByteArray>) =
        withContext(Dispatchers.IO) {
            chunks.forEachIndexed { index, chunk -> writeChunk(connection, chunk, index) }
        }

    @Suppress("MissingPermission")
    private suspend fun writeChunk(connection: GattConnection, chunk: ByteArray, index: Int) {
        val result = connection.gatt.writeCharacteristic(
            connection.writeCharacteristic,
            chunk,
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        )
        if (result != BluetoothStatusCodes.SUCCESS) {
            throw GattException("writeCharacteristic rejected chunk $index (code=$result)")
        }
        val status = withTimeout(WRITE_TIMEOUT_MS) { connection.writeAcks.receive() }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            throw GattException("chunk $index write failed (status=$status)")
        }
        delay(INTER_CHUNK_DELAY_MS)
    }

    fun disconnect(connection: GattConnection) {
        runCatching {
            connection.gatt.disconnect()
            connection.gatt.close()
        }
    }

    companion object {
        private const val REQUESTED_MTU = 517
        private const val DEFAULT_MTU = 23
        private const val CONNECT_TIMEOUT_MS = 12_000L
        private const val WRITE_TIMEOUT_MS = 5_000L
        private const val INTER_CHUNK_DELAY_MS = 15L
        private const val RETRY_BACKOFF_MS = 500L
    }
}

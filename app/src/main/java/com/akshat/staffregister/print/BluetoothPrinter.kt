package com.akshat.staffregister.print

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.akshat.staffregister.data.billing.ChosenPrinter
import com.akshat.staffregister.domain.PrintResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** What the printer list in Settings can show. */
sealed interface PairedPrinters {
    data class Found(val printers: List<ChosenPrinter>) : PairedPrinters
    data object NoBluetooth : PairedPrinters
    data object BluetoothOff : PairedPrinters
    data object NoPermission : PairedPrinters
}

/**
 * Sends print jobs to a paired Bluetooth receipt printer over the serial port profile (scope 10.1).
 * The printer is paired once in Android's Bluetooth settings and chosen in the app's Settings.
 *
 * Debug builds also list two pretend printers, so printing can be tried on an emulator: one keeps
 * what it is sent in a file, the other always fails.
 */
class BluetoothPrinter(private val context: Context) {
    private val lock = Mutex()
    private val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Android 12+ asks for "Nearby devices" before the app may see or connect to paired devices. */
    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun paired(): PairedPrinters {
        val debug = if (debuggable) listOf(DEBUG_FILE, DEBUG_FAIL) else emptyList()
        val a = adapter ?: return if (debug.isEmpty()) PairedPrinters.NoBluetooth else PairedPrinters.Found(debug)
        if (!hasPermission()) return PairedPrinters.NoPermission
        if (!a.isEnabled) return if (debug.isEmpty()) PairedPrinters.BluetoothOff else PairedPrinters.Found(debug)
        val bonded = runCatching { a.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .map { ChosenPrinter(it.address, it.name ?: it.address) }
            .sortedBy { it.name.lowercase() }
        return PairedPrinters.Found(bonded + debug)
    }

    /** Sends [chunks] to [printer]; one print at a time. Never throws. */
    suspend fun send(printer: ChosenPrinter, chunks: List<ByteArray>): PrintResult = lock.withLock {
        withContext(Dispatchers.IO) {
            when {
                debuggable && printer.address == DEBUG_FILE.address -> writeDebugFile(chunks)
                debuggable && printer.address == DEBUG_FAIL.address -> { delay(1_500); PrintResult.FAILED }
                else -> sendBluetooth(printer.address, chunks)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendBluetooth(address: String, chunks: List<ByteArray>): PrintResult {
        val a = adapter ?: return PrintResult.FAILED
        if (!hasPermission()) return PrintResult.NO_PERMISSION
        if (!a.isEnabled) return PrintResult.BLUETOOTH_OFF
        val device = runCatching { a.getRemoteDevice(address) }.getOrNull() ?: return PrintResult.FAILED
        // Searching for devices slows a connection down a lot. From Android 12 stopping a search needs
        // the "scan" permission, which the app never asks for (it never searches), so it is skipped there.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) runCatching { a.cancelDiscovery() }
        var socket: BluetoothSocket? = null
        return try {
            socket = connect { device.createRfcommSocketToServiceRecord(SPP) }
                ?: connect { device.createInsecureRfcommSocketToServiceRecord(SPP) }
                ?: return PrintResult.FAILED
            val out = socket.outputStream
            chunks.forEach { chunk ->
                // Small pieces with a pause, so cheap printers' buffers keep up.
                var i = 0
                while (i < chunk.size) {
                    val n = minOf(PIECE, chunk.size - i)
                    out.write(chunk, i, n)
                    out.flush()
                    i += n
                    delay(PAUSE_MS)
                }
            }
            // Closing at once can cut the end of the print off: give the printer time to take it all.
            delay(1_000L + chunks.sumOf { it.size } / 20)
            PrintResult.PRINTED
        } catch (e: IOException) {
            PrintResult.FAILED
        } catch (e: SecurityException) {
            PrintResult.NO_PERMISSION
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun connect(make: () -> BluetoothSocket): BluetoothSocket? {
        val socket = runCatching { make() }.getOrNull() ?: return null
        return try {
            socket.connect()
            socket
        } catch (e: IOException) {
            runCatching { socket.close() }
            null
        } catch (e: SecurityException) {
            runCatching { socket.close() }
            null
        }
    }

    private suspend fun writeDebugFile(chunks: List<ByteArray>): PrintResult {
        delay(800)
        val dir = File(context.filesDir, "debug-prints").apply { mkdirs() }
        val file = File(dir, "print-${System.currentTimeMillis()}.bin")
        file.outputStream().use { out -> chunks.forEach { out.write(it) } }
        return PrintResult.PRINTED
    }

    companion object {
        /** The serial port profile that Bluetooth receipt printers use. */
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val PIECE = 512
        private const val PAUSE_MS = 15L

        val DEBUG_FILE = ChosenPrinter("debug:file", "Test printer (debug: saves to a file)")
        val DEBUG_FAIL = ChosenPrinter("debug:fail", "Test printer (debug: always fails)")
    }
}

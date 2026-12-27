// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import androidx.test.core.app.ApplicationProvider
import com.macedonga.visor.log.EventLog
import com.macedonga.visor.setup.BondFailed
import com.macedonga.visor.setup.NearbyGlasses
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Simulated Android Bluetooth packets. There is no actual radio, firmware or Android pairing dialog here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BluetoothFlowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val nearby = NearbyGlasses(app, EventLog(app))

    @Before fun turnOn() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
    }

    private fun device(last: String, name: String) = adapter.getRemoteDevice("AA:BB:CC:00:11:" + last).also {
        shadowOf(it).setName(name)
    }

    private fun packet(last: String, name: String, manufacturer: Int, product: Int): ScanResult {
        // Test-only bridge to the Android framework parser for raw BLE records.
        val bytes = byteArrayOf(8, 0xff.toByte(), manufacturer.toByte(), (manufacturer shr 8).toByte(),
            0x80.toByte(), product.toByte(), (product shr 8).toByte(), 0, 1, 0)
        val parse = ScanRecord::class.java.getDeclaredMethod("parseFromBytes", ByteArray::class.java)
        val record = parse.invoke(null, bytes) as ScanRecord
        return ScanResult(device(last, name), 0x11, BluetoothDevice.PHY_LE_1M, ScanResult.PHY_UNUSED,
            ScanResult.SID_NOT_PRESENT, ScanResult.TX_POWER_NOT_PRESENT, -58,
            ScanResult.PERIODIC_INTERVAL_NOT_PRESENT, record, 1000L)
    }

    @Test fun onlyMetaGlassesAppearAndLeavingStopsTheRadioScan() = runBlocking {
        assertTrue(nearby.enabled)
        val scanner = shadowOf(adapter.bluetoothLeScanner)
        val result = async { withTimeout(4000) { nearby.scan().first { it.isNotEmpty() } } }
        withTimeout(3000) { while (scanner.scanCallbacks.isEmpty()) delay(10) }
        val callback = scanner.scanCallbacks.single()
        callback.onScanResult(1, packet("22", "Another device", 12, 1))
        callback.onScanResult(1, packet("23", "Meta Band 1234", 0x01ab, 1537))
        callback.onScanResult(1, packet("27", "Oculus Nova Pro Wireless", 0x01ab, 1024))
        callback.onScanResult(1, packet("28", "Meta Quest 3", 0x01ab, 1024))
        callback.onScanResult(1, packet("24", "Ray-Ban Meta 1234", 0x01ab, 1024))
        val match = result.await().single()
        assertEquals("AA:BB:CC:00:11:24", match.address)
        assertTrue(match.pairing)
        assertFalse(match.bonded)
        assertTrue(scanner.scanCallbacks.isEmpty())
    }

    @Test fun anExistingAndroidBondIsReusedWithoutControllerCredentials() = runBlocking {
        val glasses = device("21", "Ray-Ban Meta 1234")
        shadowOf(glasses).setBondState(BluetoothDevice.BOND_BONDED)
        shadowOf(adapter).setBondedDevices(setOf(glasses, device("22", "Headphones"), device("23", "Meta Band 1234"),
            device("25", "Meta Quest 3"), device("26", "Metallica BT"), device("27", "Oculus Nova Pro Wireless"),
            device("28", "Ray-Ban headset")))
        val known = nearby.bonded().single()
        assertEquals(glasses.address, known.address)
        assertTrue(known.bonded)
        assertEquals(glasses.address, withTimeout(1500) { nearby.bond(known.address) })
        assertEquals(Route.IDLE, savedRoute(app))
    }

    @Test fun lostBluetoothIsHandledBeforeCreatingABond() = runBlocking {
        shadowOf(adapter).setState(BluetoothAdapter.STATE_OFF)
        val failure = runCatching { nearby.bond("AA:BB:CC:00:11:21") }.exceptionOrNull()
        assertEquals(BondFailed.Why.BLUETOOTH_OFF, (failure as? BondFailed)?.why)
    }

    private suspend fun pendingLink(device: BluetoothDevice) = withTimeout(2500) {
        val pending = shadowOf(device)
        while (pending.bluetoothGatts.isEmpty()) delay(10)
        pending.bluetoothGatts.single()
    }

    @Test fun freshPairingAcceptsAndroidBondAndClosesTheSetupLink() = runBlocking {
        val glasses = device("31", "Ray-Ban Meta 1234")
        shadowOf(glasses).setCreatedBond(true)
        val result = async { withTimeout(4000) { nearby.bond(glasses.address) } }
        val link = pendingLink(glasses)
        shadowOf(glasses).simulateGattConnectionChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertEquals(glasses.address, result.await())
        assertTrue(shadowOf(link).isClosed)
        assertEquals(BluetoothDevice.BOND_BONDED, glasses.bondState)
        assertEquals(Route.IDLE, savedRoute(app))
    }

    @Test fun decliningAndroidPairingAndLeavingMidScanBothReleaseGatt() = runBlocking {
        val glasses = device("32", "Ray-Ban Meta 4321")
        shadowOf(glasses).setCreatedBond(false)
        val result = async { runCatching { nearby.bond(glasses.address) }.exceptionOrNull() }
        val link = pendingLink(glasses)
        shadowOf(glasses).simulateGattConnectionChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertEquals(BondFailed.Why.REFUSED, (result.await() as? BondFailed)?.why)
        assertTrue(shadowOf(link).isClosed)
        val other = device("33", "Ray-Ban Meta 3333")
        val pending = async { nearby.bond(other.address) }
        val cancelled = pendingLink(other)
        pending.cancel()
        pending.join()
        assertTrue(shadowOf(cancelled).isClosed)
    }
}

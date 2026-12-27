// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.identity.provision.generateOwnerKey
import com.macedonga.visor.settings.BackupCrypto
import com.macedonga.visor.settings.WrongPassphraseException
import java.util.Base64
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PairingTransferTest {
    private val fixture = generateOwnerKey()
    private val passphrase = "local test only".toCharArray()

    private fun backup(active: String? = "SAMPLE2", address: String = "02:00:00:00:01:02") = buildJsonObject {
        put("visor", 1)
        putJsonObject("credentials") {
            active?.let { put("currentSerial", it) }
            putJsonObject("metaLogin") { put("frla", "discard this part") }
            putJsonArray("identities") {
                addJsonObject { put("serial", "SAMPLE1") }
                addJsonObject {
                    put("serial", "SAMPLE2")
                    put("glasses_address", address)
                    put("private_key_pem", Base64.getEncoder().encodeToString(fixture.pem))
                    put("device_public_key", Base64.getEncoder().encodeToString(fixture.publicKey64))
                    put("provenance", "change-owner")
                }
            }
        }
    }

    private fun encrypted(body: JsonObject) =
        BackupCrypto.encrypt(body.toString(), "test", passphrase).toString().byteInputStream()

    @Test fun onlyActivePairIsReturned() {
        val result = pairingFromBackup(encrypted(backup()), passphrase)
        assertEquals("SAMPLE2", result.serial)
        assertEquals("02:00:00:00:01:02", result.glassesAddress)
        assertArrayEquals(fixture.pem, result.privateKeyPem)
        assertArrayEquals(fixture.publicKey64, result.devicePublicKey)
        assertEquals("change-owner", result.provenance)
    }

    @Test fun ambiguousOrMissingActivePairRequiresAChoiceInVisor() {
        for (serial in listOf(null, "OTHER")) {
            assertThrows(PairingIssue::class.java) { pairingFromBackup(encrypted(backup(serial)), passphrase) }
        }
    }

    @Test fun plainAndWrongPasswordAreRejected() {
        assertThrows(PairingIssue::class.java) { pairingFromBackup(backup().toString().byteInputStream(), passphrase) }
        assertThrows(WrongPassphraseException::class.java) {
            pairingFromBackup(encrypted(backup()), "incorrect".toCharArray())
        }
    }

    @Test fun invalidAddressAndOversizedFilesAreRejected() {
        for (bad in listOf("https://example.invalid/", "02:00:00:00:00:00", "00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff")) {
            assertThrows(IllegalArgumentException::class.java) {
                pairingFromBackup(encrypted(backup(address = bad)), passphrase)
            }
        }
        assertThrows(PairingIssue::class.java) {
            pairingFromBackup(ByteArray(8 * 1024 * 1024 + 1).inputStream(), passphrase)
        }
    }
}

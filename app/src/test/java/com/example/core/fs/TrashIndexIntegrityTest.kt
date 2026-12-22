package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashIndexIntegrityTest {

    @Test
    fun encodeAndDecode_roundTripPreservesRevisionAndPayload() {
        val payload = """[{"id":"1","name":"report.pdf"}]"""
        val encoded = TrashIndexIntegrity.encode(revision = 7L, payloadJson = payload)
        val decoded = TrashIndexIntegrity.decode(encoded)
        assertNotNull(decoded)
        assertEquals(7L, decoded!!.revision)
        assertEquals(payload, decoded.payloadJson)
        assertFalse(decoded.isLegacy)
    }

    @Test
    fun decode_detectsSilentBitFlipInsideEnvelopePayload() {
        val payload = """[{"id":"1","name":"report.pdf"}]"""
        val encoded = TrashIndexIntegrity.encode(revision = 3L, payloadJson = payload)
        val tampered = encoded.replace("report.pdf", "xeport.pdf")
        assertNull(TrashIndexIntegrity.decode(tampered))
    }

    @Test
    fun decode_supportsLegacyPlainJsonArray() {
        val legacy = """[{"id":"legacy","name":"old.txt"}]"""
        val decoded = TrashIndexIntegrity.decode(legacy)
        assertNotNull(decoded)
        assertTrue(decoded!!.isLegacy)
        assertEquals(0L, decoded.revision)
        assertEquals(legacy, decoded.payloadJson)
    }

    @Test
    fun selectBest_interruptionBetweenPrimaryAndBackupPicksHigherPrimaryAndRepairsBackup() {
        val rev10 = TrashIndexIntegrity.encode(10L, """[{"id":"a"}]""")
        val rev9 = TrashIndexIntegrity.encode(9L, """[{"id":"old"}]""")

        val result = TrashIndexIntegrity.selectBest(
            primaryRaw = rev10,
            backupRaw = rev9,
            primaryExists = true,
            backupExists = true
        )
        assertEquals(TrashIndexIntegrity.SelectedSource.PRIMARY, result.source)
        assertEquals(10L, result.snapshot?.revision)
        assertFalse(result.primaryCorrupt)
        assertFalse(result.backupCorrupt)
        assertFalse(result.shouldRepairPrimary)
        assertTrue(result.shouldRepairBackup)
    }

    @Test
    fun selectBest_corruptPrimaryRecoversFromValidBackup() {
        val corrupt = "TODFILES_TRASH_INDEX_V2\nrev=10\nsha256=deadbeef\n[{}]"
        val rev9 = TrashIndexIntegrity.encode(9L, """[{"id":"safe"}]""")

        val result = TrashIndexIntegrity.selectBest(
            primaryRaw = corrupt,
            backupRaw = rev9,
            primaryExists = true,
            backupExists = true
        )
        assertEquals(TrashIndexIntegrity.SelectedSource.BACKUP, result.source)
        assertEquals(9L, result.snapshot?.revision)
        assertTrue(result.primaryCorrupt)
        assertTrue(result.shouldRepairPrimary)
    }

    @Test
    fun selectBest_bothCorruptReportsNoneAndFlagsCorruption() {
        val result = TrashIndexIntegrity.selectBest(
            primaryRaw = "{broken",
            backupRaw = "also-broken",
            primaryExists = true,
            backupExists = true
        )
        assertEquals(TrashIndexIntegrity.SelectedSource.NONE, result.source)
        assertNull(result.snapshot)
        assertTrue(result.primaryCorrupt)
        assertTrue(result.backupCorrupt)
    }
}

package com.runmoni.app.data

import com.runmoni.app.domain.*
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class RunTransferTest {
    @Test fun authenticatedArchiveRejectsWrongPasswordAndDamagedBytes() {
        val plain = "러닝 기록과 러닝화".toByteArray()
        val key = "test-only password 2026".toCharArray()
        val output = ByteArrayOutputStream()
        TransferCipher.write(output, plain, key)
        val bytes = output.toByteArray()
        assertArrayEquals(plain, TransferCipher.read(bytes.inputStream(), key))
        assertTrue(runCatching { TransferCipher.read(bytes.inputStream(), "other test password".toCharArray()) }.isFailure)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching { TransferCipher.read(bytes.inputStream(),key) }.isFailure)
        assertTrue(runCatching { TransferCipher.read(byteArrayOf(1).inputStream(), key) }.isFailure)
        assertTrue(runCatching { TransferCipher.write(output, plain, charArrayOf()) }.isFailure)
    }

    @Test fun duplicateMatchMustIncludeExactReviewedValues() {
        val choice = OverlapDecision("hc-test", 10, 2000, 1990, 4.0, OverlapChoice.KEEP_EXISTING)
        assertTrue(choice.matches("hc-test",10,2000,1990,4.0))
        assertFalse(choice.matches("hc-test",10,2000,1990,4.1))
        assertFalse(choice.matches("hc-test",10,2001,1990,4.0))
        assertFalse(choice.matches("hc-other",10,2000,1990,4.0))
        assertTrue(sessionsOverlap(0,3600,720,4320))
        assertFalse(sessionsOverlap(0,3600,721,4321))
        assertTrue(sessionsOverlap(0,3600,800,1400))
    }

    @Test fun previewSkipsOriginalAndRestoredIds() {
        val preview = TransferPreview(listOf(TransferRow(StoredRun("restored-abc",1L),emptyList(),1,"","",0L,"")),emptyMap())
        assertTrue(preview.fresh(setOf("abc")).isEmpty())
        assertTrue(preview.fresh(setOf("restored-abc")).isEmpty())
        assertEquals(1,preview.fresh(setOf("xyz")).size)
    }
}

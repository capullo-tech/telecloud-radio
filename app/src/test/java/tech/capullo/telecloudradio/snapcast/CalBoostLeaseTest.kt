package tech.capullo.telecloudradio.snapcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalBoostLeaseTest {

    @Test
    fun `a phone finds its own entry among several and reads what was written`() {
        val targets = mapOf("aaaa1111" to 50, "bbbb2222#2" to 70)
        val raw = CalBoostLease.format(targets, expiryMs = 1_800_000_000_000L)!!

        val entry = CalBoostLease.entryFor(raw, "bbbb2222")!!

        assertEquals(CalBoostLease.Entry(70, 1_800_000_000_000L), CalBoostLease.read(entry))
    }

    @Test
    fun `a client id with colons keeps its numbers`() {
        val raw = CalBoostLease.format(mapOf("00:11:22:33:44:55" to 40), expiryMs = 123L)!!

        val entry = CalBoostLease.entryFor(raw, "00:11:22:33:44:55")!!

        assertEquals(CalBoostLease.Entry(40, 123L), CalBoostLease.read(entry))
    }

    @Test
    fun `a lease for other phones only names nobody here`() {
        val raw = CalBoostLease.format(mapOf("aaaa1111" to 50), expiryMs = 123L)!!

        assertNull(CalBoostLease.entryFor(raw, "cccc3333"))
    }

    @Test
    fun `a run that raises nobody publishes no lease`() {
        assertNull(CalBoostLease.format(emptyMap(), expiryMs = 123L))
    }

    @Test
    fun `an entry without numbers is not a lease`() {
        assertNull(CalBoostLease.read("aaaa1111:loud:soon"))
    }
}

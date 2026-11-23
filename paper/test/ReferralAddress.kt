import mc.xalitoria.refer.paper.data.model.Ranked
import mc.xalitoria.refer.paper.data.model.Standing
import mc.xalitoria.refer.paper.service.ReferralService
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReferralAddress {
    private fun name(host: String, domain: String = "xalitoria.com") = ReferralService.referrerName(host, domain)

    @Test
    fun `the name is the first part of a subdomain`() {
        assertEquals("audizian", name("audizian.xalitoria.com"))
        assertEquals("audizian", name("Audizian.Xalitoria.COM"))
        assertEquals("audizian", name("audizian.xalitoria.com."))
        assertEquals("audizian", name("audizian.xalitoria.com:25565"))
        assertEquals("a_b1", name("a_b1.xalitoria.com", ".XaliToria.com"))
    }

    @Test
    fun `other addresses name no one`() {
        assertNull(name("xalitoria.com"))
        assertNull(name(".xalitoria.com"))
        assertNull(name("a.b.xalitoria.com"))
        assertNull(name("audizian.example.com"))
        assertNull(name("audizian.notxalitoria.com"))
        assertNull(name("localhost"))
        assertNull(name("1.2.3.4"))
        assertNull(name("bad name.xalitoria.com"))
        assertNull(name("${"a".repeat(25)}.xalitoria.com"))
    }

    private fun ranked(vararg totals: Int) =
        totals.mapIndexed { i, total -> Ranked(i + 1, Standing(UUID.nameUUIDFromBytes(byteArrayOf(i.toByte())), "p$i", total, 0)) }

    @Test
    fun `a raffle gives a ticket per referral`() {
        assertNull(ReferralService.draw(emptyList()))
        assertNull(ReferralService.draw(ranked(0, 0)))
        val entries = ranked(3, 1)
        val wins = IntArray(2)
        val random = Random(42)
        repeat(4000) { wins[if (ReferralService.draw(entries, random)!!.name == "p0") 0 else 1]++ }
        assertTrue(wins[0] in 2800..3200, "the one with 3 of 4 tickets wins about three times in four: ${wins.toList()}")
        assertNotNull(ReferralService.draw(entries))
    }

    @Test
    fun `placeholders report 0 percent without a referral, 100 when complete, cap playtime at requirement, and format referrer address`() {
        val twoHours = 7_200_000L
        assertEquals("", ReferralService.Progress.Unknown.percent(twoHours))
        assertNull(ReferralService.Progress.Unknown.seconds(twoHours))
        assertEquals("", ReferralService.Progress.Unknown.referrerAddress("rosaic.net"))

        assertEquals("0", ReferralService.Progress.None.percent(twoHours))
        assertEquals(0L, ReferralService.Progress.None.seconds(twoHours))
        assertNull(ReferralService.Progress.None.referrerName())
        assertEquals("", ReferralService.Progress.None.referrerAddress("rosaic.net"))

        val open = ReferralService.Progress.Open(3_600_000L, "Alice")
        assertEquals("50", open.percent(twoHours))
        assertEquals(3600L, open.seconds(twoHours))
        assertEquals("Alice", open.referrerName())
        assertEquals("Alice.rosaic.net", open.referrerAddress("rosaic.net"))

        val openOver = ReferralService.Progress.Open(7_313_000L, "Alice")
        assertEquals("100", openOver.percent(twoHours))
        assertEquals(7200L, openOver.seconds(twoHours))

        val done = ReferralService.Progress.Done(7_200_000L, "Alice")
        assertEquals("100", done.percent(twoHours))
        assertEquals(7200L, done.seconds(twoHours))
        assertEquals("Alice", done.referrerName())
        assertEquals("Alice.rosaic.net", done.referrerAddress("rosaic.net"))

        val doneOver = ReferralService.Progress.Done(7_313_000L, "Alice")
        assertEquals("100", doneOver.percent(twoHours))
        assertEquals(7200L, doneOver.seconds(twoHours))
    }
}

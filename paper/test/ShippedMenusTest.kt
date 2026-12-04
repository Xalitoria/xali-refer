import mc.xalitoria.refer.paper.external.MenuHook
import mc.xalitoria.refer.paper.external.ShippedMenus
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShippedMenusTest {
    @Test
    fun `shipped menus exist, use modern matrix syntax, and reference xalirefer catalogs`() {
        val menus = MenuHook.shippedMenus()
        assertEquals(ShippedMenus.NAMES.toSet(), menus.keys)
        val oldLayout = Regex("(?m)^(layout|legend)\\b")
        for ([name, text] in menus) {
            assertTrue("matrix {" in text, "$name must define matrix { ... }")
            assertFalse(oldLayout.containsMatchIn(text), "$name must not use legacy top-level layout/legend")
            assertTrue("xalirefer:" in text, "$name must reference xalirefer:* catalog or action")
            // Validate every matrix cell row is 9 characters wide.
            val cellsLine = text.lineSequence().firstOrNull { "cells =" in it }
            assertTrue(cellsLine != null, "$name must define matrix.cells")
            val rows = Regex("\"([^\"]+)\"").findAll(cellsLine).map { it.groupValues[1] }.toList()
            assertEquals(6, rows.size, "$name should have 6 rows for size=54")
            for (row in rows) assertEquals(9, row.length, "$name row '$row' must have 9 columns")
        }
    }

    @Test
    fun `write creates missing menus, preserves admin edits, and reset backs up to conf bak`() {
        val dir = Files.createTempDirectory("xalirefer-menus-test")
        try {
            val shipped = MenuHook.shippedMenus()
            // First write creates all menus.
            val created = ShippedMenus.write(dir, shipped)
            assertEquals(ShippedMenus.NAMES, created)
            assertTrue(dir.resolve("refer.conf").exists())
            assertTrue(dir.resolve("top.conf").exists())
            assertFalse(dir.resolve("refer.conf.bak").exists())

            // Second write leaves everything alone.
            assertEquals(emptyList(), ShippedMenus.write(dir, shipped))

            // Admin edits refer.conf; normal write never overwrites it.
            dir.resolve("refer.conf").writeText("# custom admin menu\n")
            assertEquals(emptyList(), ShippedMenus.write(dir, shipped))
            assertEquals("# custom admin menu\n", dir.resolve("refer.conf").readText())

            // Reset replaces differing file and backs up admin's copy to .conf.bak.
            val reset = ShippedMenus.write(dir, shipped, replace = true)
            assertEquals(listOf("refer"), reset)
            assertEquals(shipped["refer"], dir.resolve("refer.conf").readText())
            assertEquals("# custom admin menu\n", dir.resolve("refer.conf.bak").readText())
            assertFalse(dir.resolve("top.conf.bak").exists())
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}

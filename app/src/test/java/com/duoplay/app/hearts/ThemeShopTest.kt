package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.ThemeShop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeShopTest {

    @Test
    fun eightThemesInOrder() {
        val ids = ThemeShop.THEMES.map { it.id }
        assertEquals(
            listOf(
                "midnight_navy", "rose_blush", "ocean_teal", "forest_green",
                "sunset_gold", "lavender_dream", "crimson_love", "emerald_luxe",
            ),
            ids,
        )
    }

    @Test
    fun themePrices() {
        val prices = ThemeShop.THEMES.associate { it.id to it.price }
        assertEquals(0, prices["midnight_navy"])
        assertEquals(100, prices["rose_blush"])
        assertEquals(150, prices["ocean_teal"])
        assertEquals(200, prices["forest_green"])
        assertEquals(250, prices["sunset_gold"])
        assertEquals(300, prices["lavender_dream"])
        assertEquals(400, prices["crimson_love"])
        assertEquals(500, prices["emerald_luxe"])
    }

    @Test
    fun themeNames() {
        assertEquals("Midnight Navy", ThemeShop.themeById("midnight_navy")?.name)
        assertEquals("Rose Blush", ThemeShop.themeById("rose_blush")?.name)
        assertEquals("Emerald Luxe", ThemeShop.themeById("emerald_luxe")?.name)
    }

    @Test
    fun themeByIdUnknownReturnsNull() {
        assertNull(ThemeShop.themeById("no_such_theme"))
        assertNull(ThemeShop.themeById(""))
    }

    @Test
    fun defaultThemeIsFreeAndOwnedByEveryone() {
        assertTrue(ThemeShop.isOwned("midnight_navy", emptySet()))
        assertEquals(0, ThemeShop.themeById("midnight_navy")?.price)
    }

    @Test
    fun isOwnedChecksPurchasedSet() {
        assertTrue(ThemeShop.isOwned("rose_blush", setOf("rose_blush")))
        assertFalse(ThemeShop.isOwned("rose_blush", emptySet()))
        assertFalse(ThemeShop.isOwned("ocean_teal", setOf("rose_blush")))
    }

    @Test
    fun buySucceedsAndReturnsNewBalanceAndOwnedSet() {
        val result = ThemeShop.buy(200, "rose_blush", emptySet())
        assertTrue(result.isSuccess)
        val (balance, owned) = result.getOrNull()!!
        assertEquals(100, balance)
        assertEquals(setOf("rose_blush"), owned)
    }

    @Test
    fun buyKeepsPreviouslyOwnedThemes() {
        val result = ThemeShop.buy(500, "ocean_teal", setOf("rose_blush"))
        assertTrue(result.isSuccess)
        assertEquals(setOf("rose_blush", "ocean_teal"), result.getOrNull()!!.second)
        assertEquals(350, result.getOrNull()!!.first)
    }

    @Test
    fun buyFailsWhenInsufficient() {
        val result = ThemeShop.buy(99, "rose_blush", emptySet())
        assertTrue(result.isFailure)
        assertEquals("Not enough hearts.", result.exceptionOrNull()?.message)
    }

    @Test
    fun buyFailsWhenAlreadyOwned() {
        val result = ThemeShop.buy(1000, "rose_blush", setOf("rose_blush"))
        assertTrue(result.isFailure)
    }

    @Test
    fun buyFailsForDefaultThemeBecauseAlreadyOwned() {
        assertTrue(ThemeShop.buy(1000, "midnight_navy", emptySet()).isFailure)
    }

    @Test
    fun buyFailsForUnknownTheme() {
        assertTrue(ThemeShop.buy(1000, "no_such_theme", emptySet()).isFailure)
    }

    @Test
    fun canBuyRules() {
        assertTrue(ThemeShop.canBuy(100, "rose_blush", emptySet()))
        assertFalse(ThemeShop.canBuy(99, "rose_blush", emptySet()))
        assertFalse(ThemeShop.canBuy(1000, "rose_blush", setOf("rose_blush")))
        assertFalse(ThemeShop.canBuy(1000, "no_such_theme", emptySet()))
        assertFalse(ThemeShop.canBuy(1000, "midnight_navy", emptySet()))
    }

    @Test
    fun themeHexValues() {
        val navy = ThemeShop.themeById("midnight_navy")!!
        assertEquals(0xFF0B1E33, navy.primaryHex)
        assertEquals(0xFFE3A82B, navy.accentHex)
        assertEquals(0xFF14304F, navy.boardHex)
        val luxe = ThemeShop.themeById("emerald_luxe")!!
        assertEquals(0xFF065F46, luxe.primaryHex)
        assertEquals(0xFF10B981, luxe.accentHex)
    }
}

package com.duoplay.app.domain.engine

/**
 * Theme shop: eight colour themes, bought with hearts. The default theme
 * (Midnight Navy) is free and owned by everyone. Pure logic, no Android classes.
 */
object ThemeShop {
    data class ThemeDef(
        val id: String,
        val name: String,
        val price: Int,
        val primaryHex: Long,
        val backgroundHex: Long,
        val surfaceHex: Long,
        val accentHex: Long,
        val boardHex: Long,
        /**
         * Player Two accent for this theme (Phase 6). Together with
         * [accentHex] (Player One) it is the theme's P1/P2 pair that
         * board components read through DuoPlayThemeColors instead of
         * hardcoding coral/teal. Defaults to brand teal; every theme
         * below sets an explicit complementary partner so the two
         * players are never the same hue family.
         */
        val playerTwoHex: Long = 0xFF12A594,
        /**
         * Reward colour for this theme (Phase 6). Defaults to brand
         * marigold, always rendered with plum text.
         */
        val rewardHex: Long = 0xFFFFC23D,
    )

    val THEMES: List<ThemeDef> = listOf(
        ThemeDef("midnight_navy", "Midnight Navy", 0, 0xFF0B1E33, 0xFFF7F3EC, 0xFFF7F3EC, 0xFFE3A82B, 0xFF14304F),
        ThemeDef("rose_blush", "Rose Blush", 100, 0xFF9D2C4A, 0xFFFFF1F2, 0xFFFFF1F2, 0xFFE76F8A, 0xFFF6D9DE, 0xFF2A9D8F),
        ThemeDef("ocean_teal", "Ocean Teal", 150, 0xFF0F766E, 0xFFEFFAF8, 0xFFEFFAF8, 0xFF2A9D8F, 0xFFD3EEEA, 0xFFF0533F),
        ThemeDef("forest_green", "Forest Green", 200, 0xFF2D5A3D, 0xFFF1F7F0, 0xFFF1F7F0, 0xFF6FA368, 0xFFDCEAD9, 0xFFF0533F),
        ThemeDef("sunset_gold", "Sunset Gold", 250, 0xFF9A5B00, 0xFFFFF7E6, 0xFFFFF7E6, 0xFFE3A82B, 0xFFF2DFAE, 0xFF12A594),
        ThemeDef("lavender_dream", "Lavender Dream", 300, 0xFF5B4B8A, 0xFFF5F1FB, 0xFFF5F1FB, 0xFF9B7ED9, 0xFFE4DCF5, 0xFFF0533F),
        ThemeDef("crimson_love", "Crimson Love", 400, 0xFF8E1B2F, 0xFFFFF0F0, 0xFFFFF0F0, 0xFFE63946, 0xFFF6CFCF, 0xFF12A594),
        ThemeDef("emerald_luxe", "Emerald Luxe", 500, 0xFF065F46, 0xFFEFFAF3, 0xFFEFFAF3, 0xFF10B981, 0xFFCDEEDD, 0xFFF0533F),
    )

    fun themeById(id: String): ThemeDef? = THEMES.firstOrNull { it.id == id }

    /** The default theme is owned by everyone; other themes need a purchase. */
    fun isOwned(themeId: String, owned: Set<String>): Boolean =
        themeId == "midnight_navy" || themeId in owned

    /** True when the theme exists, is not already owned, and [balance] covers its price. */
    fun canBuy(balance: Int, themeId: String, owned: Set<String>): Boolean {
        val theme = themeById(themeId) ?: return false
        if (isOwned(themeId, owned)) return false
        return balance >= theme.price
    }

    /**
     * Buys a theme: returns the new balance and the new owned set.
     * Fails when the theme is unknown, already owned, or the balance is
     * too low.
     */
    fun buy(balance: Int, themeId: String, owned: Set<String>): Result<Pair<Int, Set<String>>> {
        val theme = themeById(themeId)
            ?: return Result.failure(IllegalArgumentException("Unknown theme: $themeId"))
        if (isOwned(themeId, owned)) {
            return Result.failure(IllegalArgumentException("Theme already owned: $themeId"))
        }
        if (balance < theme.price) {
            return Result.failure(IllegalArgumentException("Not enough hearts."))
        }
        return Result.success((balance - theme.price) to (owned + themeId))
    }
}

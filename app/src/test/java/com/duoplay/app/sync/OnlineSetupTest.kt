package com.duoplay.app.sync

import com.duoplay.app.domain.engine.OnlineSetup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSetupTest {

    @Test
    fun sameMatchIdGivesSameSeedOnRepeat() {
        val first = OnlineSetup.seedForMatch("match-550e8400-e29b-41d4-a716-446655440000")
        val second = OnlineSetup.seedForMatch("match-550e8400-e29b-41d4-a716-446655440000")
        assertEquals(first, second)
    }

    @Test
    fun differentMatchIdsGiveDifferentSeeds() {
        val seedOne = OnlineSetup.seedForMatch("match-aaa")
        val seedTwo = OnlineSetup.seedForMatch("match-bbb")
        val seedThree = OnlineSetup.seedForMatch("match-ccc")
        assertNotEquals(seedOne, seedTwo)
        assertNotEquals(seedOne, seedThree)
        assertNotEquals(seedTwo, seedThree)
    }

    @Test
    fun emptyMatchIdSeedIsTheFnvOffsetBasis() {
        // No bytes are hashed, so the seed is the FNV-1a offset basis itself.
        assertEquals(-3750763034362895579L, OnlineSetup.seedForMatch(""))
    }

    @Test
    fun setupJsonRoundTripWithoutExtra() {
        val seed = OnlineSetup.seedForMatch("match-round-trip")
        val json = OnlineSetup.buildSetupJson(seed)
        val parsed = OnlineSetup.parseSetupJson(json)
        assertEquals(seed, parsed?.seed)
        assertNull(parsed?.extraJson)
    }

    @Test
    fun setupJsonRoundTripWithExtraFields() {
        val seed = OnlineSetup.seedForMatch("match-extra")
        val json = OnlineSetup.buildSetupJson(seed, """{"boardSize":5,"category":"LOVE"}""")
        val parsed = OnlineSetup.parseSetupJson(json)
        assertEquals(seed, parsed?.seed)
        val extra = parsed?.extraJson
        assertTrue(extra != null && extra.contains("boardSize"))
        assertTrue(extra != null && extra.contains("5"))
        assertTrue(extra != null && extra.contains("LOVE"))
    }

    @Test
    fun buildSetupJsonForMatchDerivesTheSeed() {
        val json = OnlineSetup.buildSetupJsonForMatch("match-derive")
        val parsed = OnlineSetup.parseSetupJson(json)
        assertEquals(OnlineSetup.seedForMatch("match-derive"), parsed?.seed)
    }

    @Test
    fun extraTypeAndSeedFieldsNeverOverrideTheEnvelope() {
        val json = OnlineSetup.buildSetupJson(
            seed = 42L,
            extraJson = """{"type":"move","seed":99,"note":"hi"}""",
        )
        val parsed = OnlineSetup.parseSetupJson(json)
        assertEquals(42L, parsed?.seed)
        assertTrue(parsed?.extraJson?.contains("hi") == true)
    }

    @Test
    fun malformedExtraJsonIsIgnored() {
        val json = OnlineSetup.buildSetupJson(7L, "not json at all")
        val parsed = OnlineSetup.parseSetupJson(json)
        assertEquals(7L, parsed?.seed)
        assertNull(parsed?.extraJson)
    }

    @Test
    fun malformedSetupJsonReturnsNull() {
        assertNull(OnlineSetup.parseSetupJson("not json"))
        assertNull(OnlineSetup.parseSetupJson(""))
        assertNull(OnlineSetup.parseSetupJson("""{"cell":4}"""))
        assertNull(OnlineSetup.parseSetupJson("""{"seed":123}"""))
        assertNull(OnlineSetup.parseSetupJson("""{"type":"move","seed":123}"""))
        assertNull(OnlineSetup.parseSetupJson("""{"type":"setup"}"""))
        assertNull(OnlineSetup.parseSetupJson("""{"type":"setup","seed":"abc"}"""))
        assertNull(OnlineSetup.parseSetupJson("""[1,2,3]"""))
    }

    @Test
    fun builtEnvelopeHasSetupTypeAndNumericSeed() {
        val json = OnlineSetup.buildSetupJson(123L)
        assertTrue(json.contains("\"type\":\"setup\""))
        assertTrue(json.contains("\"seed\":123"))
    }
}

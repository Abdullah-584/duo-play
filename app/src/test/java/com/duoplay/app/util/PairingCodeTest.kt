package com.duoplay.app.util

import com.duoplay.app.core.util.InviteCodeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Unit tests for invite-code generation. Pure JVM, no Android imports.
 *
 * LocalPairingRepository.generateInviteCode delegates directly to
 * [InviteCodeGenerator.generate], so testing the generator tests the
 * codes the repository hands out. The repository itself is not
 * instantiated here because it depends on Android DataStore and cannot
 * compile with standalone kotlinc.
 */
class PairingCodeTest {

    private val allowed = InviteCodeGenerator.CHARSET.toSet()

    @Test
    fun code_isSixCharactersLong() {
        repeat(20) {
            assertEquals(6, InviteCodeGenerator.generate().length)
        }
    }

    @Test
    fun code_usesOnlyAllowedCharacters() {
        repeat(100) {
            val code = InviteCodeGenerator.generate()
            for (char in code) {
                assertTrue("Character '$char' in code $code is not allowed", char in allowed)
            }
        }
    }

    @Test
    fun code_neverContains_O_zero_I_or_1() {
        val forbidden = setOf('O', '0', 'I', '1')
        repeat(100) {
            val code = InviteCodeGenerator.generate()
            for (char in code) {
                assertFalse("Character '$char' in code $code is forbidden", char in forbidden)
            }
        }
    }

    @Test
    fun code_charsetItself_excludesAmbiguousCharacters() {
        assertFalse('O' in InviteCodeGenerator.CHARSET)
        assertFalse('0' in InviteCodeGenerator.CHARSET)
        assertFalse('I' in InviteCodeGenerator.CHARSET)
        assertFalse('1' in InviteCodeGenerator.CHARSET)
        assertEquals(32, InviteCodeGenerator.CHARSET.length)
    }

    @Test
    fun codes_differAcrossCalls() {
        val codes = (1..50).map { InviteCodeGenerator.generate() }.toSet()
        assertTrue("Expected mostly distinct codes, got only ${codes.size} distinct of 50", codes.size > 40)
    }

    @Test
    fun seededRandom_isDeterministic() {
        val first = InviteCodeGenerator.generate(Random(1234))
        val second = InviteCodeGenerator.generate(Random(1234))
        assertEquals(first, second)
    }

    @Test
    fun differentSeeds_produceDifferentCodes() {
        val first = InviteCodeGenerator.generate(Random(1))
        val second = InviteCodeGenerator.generate(Random(2))
        assertTrue(first != second)
    }

    @Test
    fun codeLengthConstant_isSix() {
        assertEquals(6, InviteCodeGenerator.CODE_LENGTH)
    }
}

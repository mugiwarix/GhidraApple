package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PunycodeTest {

    @Test
    fun `decode empty string returns empty string`() {
        assertEquals("", Punycode.decode(""))
    }

    @Test
    fun `decode pure ASCII with delimiter returns basic part`() {
        // When there's a delimiter followed by no encoded chars, just return basic part
        val decoded = Punycode.decode("abc_")
        assertEquals("abc", decoded)
    }

    @Test
    fun `decode simple Punycode`() {
        // "münchen" in Punycode (using underscore as delimiter per Swift convention)
        // The basic part is "mnchen", and "3ya" encodes the 'ü' position
        val decoded = Punycode.decode("mnchen_3ya")
        assertEquals("münchen", decoded)
    }

    @Test
    fun `decode Greek identifier`() {
        // Example: Greek word - testing that we get some Unicode output
        val decoded = Punycode.decode("_ixaef")
        assertNotNull(decoded)
        // Result should contain non-ASCII characters
        assertTrue(decoded.any { it.code > 127 })
    }

    @Test
    fun `decode returns null for invalid input`() {
        // Invalid characters in encoded portion
        assertNull(Punycode.decode("test_!!!"))
    }

    @Test
    fun `decodeSwiftIdentifier handles 0 prefix with delimiter`() {
        // Single 0 prefix for Punycode - with basic part and delimiter
        val result = Punycode.decodeSwiftIdentifier("0abc_")
        assertEquals("abc", result)
    }

    @Test
    fun `decodeSwiftIdentifier handles 00 prefix with delimiter`() {
        // Double 0 prefix for word substitution Punycode
        val result = Punycode.decodeSwiftIdentifier("00abc_")
        assertEquals("abc", result)
    }

    @Test
    fun `decodeSwiftIdentifier returns non-punycode as-is`() {
        assertEquals("normalIdentifier", Punycode.decodeSwiftIdentifier("normalIdentifier"))
        assertEquals("CamelCase", Punycode.decodeSwiftIdentifier("CamelCase"))
        assertEquals("with123numbers", Punycode.decodeSwiftIdentifier("with123numbers"))
    }

    @Test
    fun `decodeSwiftIdentifier handles just 0`() {
        // Edge case: single "0" - this is the boundary condition
        // With just "0", the length is 1 so the second condition fails
        val result = Punycode.decodeSwiftIdentifier("0")
        assertEquals("0", result) // Returns as-is since length == 1
    }

    @Test
    fun `decode handles delimiter at start`() {
        // Delimiter at start means no basic characters, only encoded
        val decoded = Punycode.decode("_a")
        assertNotNull(decoded)
    }

    @Test
    fun `decode handles various European characters`() {
        // "naïve" - French word with diaeresis
        // Basic part "nave" (without the i), and encoded part places 'ï'
        val decoded = Punycode.decode("nave_mpa")
        assertNotNull(decoded)
        // Should contain non-ASCII
        assertTrue(decoded?.any { it.code > 127 } == true)
    }

    @Test
    fun `decode handles pure basic with empty encoded`() {
        // Just basic characters followed by delimiter - no encoded portion
        assertEquals("hello", Punycode.decode("hello_"))
        assertEquals("test", Punycode.decode("test_"))
    }

    @Test
    fun `decode produces non-ASCII from encoded portion`() {
        // When we have an encoded portion, it should produce non-ASCII characters
        // Using mnchen_3ya which is known to work from our simple Punycode test
        val decoded = Punycode.decode("mnchen_3ya")
        assertNotNull(decoded)
        assertEquals("münchen", decoded)
    }

    @Test
    fun `decodeSwiftIdentifier with punycode content`() {
        // 0-prefixed identifier with actual Punycode - münchen
        val result = Punycode.decodeSwiftIdentifier("0mnchen_3ya")
        assertEquals("münchen", result)
    }
}

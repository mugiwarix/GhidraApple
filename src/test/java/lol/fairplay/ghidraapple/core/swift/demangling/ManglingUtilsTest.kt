package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManglingUtilsTest {

    @Test
    fun `getManglingPrefixLength returns correct length for Swift 4+ symbols`() {
        // Standard Swift 4+ prefixes
        assertEquals(2, ManglingUtils.getManglingPrefixLength("\$s4test"))
        assertEquals(2, ManglingUtils.getManglingPrefixLength("\$S4test"))

        // Stable ABI prefixes (with leading underscore)
        assertEquals(3, ManglingUtils.getManglingPrefixLength("_\$s4test"))
        assertEquals(3, ManglingUtils.getManglingPrefixLength("_\$S4test"))

        // Swift 3 prefix
        assertEquals(3, ManglingUtils.getManglingPrefixLength("_T04test"))
    }

    @Test
    fun `getManglingPrefixLength returns 0 for non-mangled names`() {
        assertEquals(0, ManglingUtils.getManglingPrefixLength(""))
        assertEquals(0, ManglingUtils.getManglingPrefixLength("_main"))
        assertEquals(0, ManglingUtils.getManglingPrefixLength("printf"))
        assertEquals(0, ManglingUtils.getManglingPrefixLength("_objc_msgSend"))
    }

    @Test
    fun `isMangledName identifies Swift 4+ mangled names`() {
        assertTrue(ManglingUtils.isMangledName("\$s4test3fooyyF"))
        assertTrue(ManglingUtils.isMangledName("\$S4test3fooyyF"))
        assertTrue(ManglingUtils.isMangledName("_\$s4test3fooyyF"))
        assertTrue(ManglingUtils.isMangledName("_T04test3fooyyF"))

        assertFalse(ManglingUtils.isMangledName(""))
        assertFalse(ManglingUtils.isMangledName("_Tfoo"))  // Old Swift without proper format
        assertFalse(ManglingUtils.isMangledName("regular_function"))
    }

    @Test
    fun `isSwiftSymbol includes old Swift prefix`() {
        // Modern prefixes
        assertTrue(ManglingUtils.isSwiftSymbol("\$s4test"))
        assertTrue(ManglingUtils.isSwiftSymbol("_\$s4test"))

        // Old Swift prefix (should be true for isSwiftSymbol but false for isMangledName)
        assertTrue(ManglingUtils.isSwiftSymbol("_TF4test3fooFT_T_"))

        assertFalse(ManglingUtils.isSwiftSymbol(""))
        assertFalse(ManglingUtils.isSwiftSymbol("regular"))
    }

    @Test
    fun `encodeSpecializationPass and decodeSpecializationPass are inverse`() {
        for (pass in SpecializationPass.entries) {
            val encoded = ManglingUtils.encodeSpecializationPass(pass)
            val decoded = ManglingUtils.decodeSpecializationPass(encoded)
            assertEquals(pass, decoded)
        }
    }

    @Test
    fun `decodeSpecializationPass returns null for invalid char`() {
        assertNull(ManglingUtils.decodeSpecializationPass('z'))
        assertNull(ManglingUtils.decodeSpecializationPass('A'))
    }

    @Test
    fun `character extension functions work correctly`() {
        with(ManglingUtils) {
            // isDigit
            assertTrue('0'.isDigit())
            assertTrue('5'.isDigit())
            assertTrue('9'.isDigit())
            assertFalse('a'.isDigit())

            // isLowercase
            assertTrue('a'.isLowercase())
            assertTrue('z'.isLowercase())
            assertFalse('A'.isLowercase())
            assertFalse('0'.isLowercase())

            // isUppercase
            assertTrue('A'.isUppercase())
            assertTrue('Z'.isUppercase())
            assertFalse('a'.isUppercase())

            // isLetter
            assertTrue('a'.isLetter())
            assertTrue('Z'.isLetter())
            assertFalse('0'.isLetter())

            // isAlphanumeric
            assertTrue('a'.isAlphanumeric())
            assertTrue('0'.isAlphanumeric())
            assertFalse('_'.isAlphanumeric())

            // isIdentifierStart
            assertTrue('a'.isIdentifierStart())
            assertTrue('_'.isIdentifierStart())
            assertFalse('0'.isIdentifierStart())

            // isIdentifierContinue
            assertTrue('a'.isIdentifierContinue())
            assertTrue('0'.isIdentifierContinue())
            assertTrue('_'.isIdentifierContinue())
            assertFalse('-'.isIdentifierContinue())
        }
    }
}

class ValueWitnessKindTest {

    @Test
    fun `fromMangling returns correct kind`() {
        assertEquals(ValueWitnessKind.Destroy, ValueWitnessKind.fromMangling("xx"))
        assertEquals(ValueWitnessKind.AssignWithCopy, ValueWitnessKind.fromMangling("ca"))
        assertEquals(ValueWitnessKind.AssignWithTake, ValueWitnessKind.fromMangling("ta"))
        assertEquals(ValueWitnessKind.InitializeWithCopy, ValueWitnessKind.fromMangling("cp"))
        assertEquals(ValueWitnessKind.InitializeWithTake, ValueWitnessKind.fromMangling("tk"))
    }

    @Test
    fun `fromMangling returns null for invalid mangling`() {
        assertNull(ValueWitnessKind.fromMangling("zz"))
        assertNull(ValueWitnessKind.fromMangling(""))
        assertNull(ValueWitnessKind.fromMangling("invalid"))
    }

    @Test
    fun `all manglings are 2 characters`() {
        for (kind in ValueWitnessKind.entries) {
            assertEquals(2, kind.mangling.length, "Mangling for $kind should be 2 characters")
        }
    }

    @Test
    fun `all manglings are unique`() {
        val manglings = ValueWitnessKind.entries.map { it.mangling }
        assertEquals(manglings.size, manglings.toSet().size, "All manglings should be unique")
    }
}

class AutoDiffFunctionKindTest {

    @Test
    fun `fromChar returns correct kind`() {
        assertEquals(AutoDiffFunctionKind.JVP, AutoDiffFunctionKind.fromChar('f'))
        assertEquals(AutoDiffFunctionKind.VJP, AutoDiffFunctionKind.fromChar('r'))
        assertEquals(AutoDiffFunctionKind.Differential, AutoDiffFunctionKind.fromChar('d'))
        assertEquals(AutoDiffFunctionKind.Pullback, AutoDiffFunctionKind.fromChar('p'))
    }

    @Test
    fun `fromChar returns null for invalid char`() {
        assertNull(AutoDiffFunctionKind.fromChar('x'))
        assertNull(AutoDiffFunctionKind.fromChar('0'))
    }
}

class SymbolicReferenceKindTest {

    @Test
    fun `fromCode returns correct kind`() {
        assertEquals(SymbolicReferenceKind.Context, SymbolicReferenceKind.fromCode(0x01))
        assertEquals(SymbolicReferenceKind.ContextDescriptor, SymbolicReferenceKind.fromCode(0x02))
        assertEquals(SymbolicReferenceKind.AccessorFunctionReference, SymbolicReferenceKind.fromCode(0x09))
        assertEquals(SymbolicReferenceKind.ObjectiveCProtocol, SymbolicReferenceKind.fromCode(0x0C))
    }

    @Test
    fun `fromCode returns null for invalid code`() {
        assertNull(SymbolicReferenceKind.fromCode(0x00))
        assertNull(SymbolicReferenceKind.fromCode(0xFF))
    }
}

class FunctionSigSpecializationParamKindTest {

    @Test
    fun `fromValue returns correct base kind`() {
        assertEquals(
            FunctionSigSpecializationParamKind.ConstantPropFunction,
            FunctionSigSpecializationParamKind.fromValue(0)
        )
        assertEquals(
            FunctionSigSpecializationParamKind.ClosureProp,
            FunctionSigSpecializationParamKind.fromValue(5)
        )
        assertEquals(
            FunctionSigSpecializationParamKind.BoxToStack,
            FunctionSigSpecializationParamKind.fromValue(7)
        )
    }

    @Test
    fun `fromValue handles option flags`() {
        // With Dead flag set
        val withDead = 5 or FunctionSigSpecializationParamKind.Dead
        assertEquals(
            FunctionSigSpecializationParamKind.ClosureProp,
            FunctionSigSpecializationParamKind.fromValue(withDead)
        )
    }

    @Test
    fun `option flags have correct values`() {
        assertEquals(64, FunctionSigSpecializationParamKind.Dead)
        assertEquals(128, FunctionSigSpecializationParamKind.OwnedToGuaranteed)
        assertEquals(256, FunctionSigSpecializationParamKind.SROA)
    }
}

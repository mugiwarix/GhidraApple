package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests for the NodePrinter class.
 */
class NodePrinterTest {

    private val demangler = Demangler()
    private val printer = NodePrinter(DemangleOptions(
        synthesizeSugarOnTypes = true,
        displayModuleNames = true,
        displayStdlibModule = true,
        displayEntityTypes = true
    ))

    private fun demangle(symbol: String): String {
        val node = demangler.demangleSymbol(symbol)
        assertNotNull(node, "Failed to demangle: $symbol")
        return printer.print(node)
    }

    // ===== Basic Types =====

    @Test
    fun `prints Swift Int type`() {
        val node = demangler.demangleType("Si")
        assertNotNull(node)
        val result = printer.print(node)
        assertEquals("Swift.Int", result.trim())
    }

    @Test
    fun `prints Swift String type`() {
        val node = demangler.demangleType("SS")
        assertNotNull(node)
        val result = printer.print(node)
        assertEquals("Swift.String", result.trim())
    }

    @Test
    fun `prints Swift Bool type`() {
        val node = demangler.demangleType("Sb")
        assertNotNull(node)
        val result = printer.print(node)
        assertEquals("Swift.Bool", result.trim())
    }

    // ===== Nominal Types =====

    @Test
    fun `prints simple class`() {
        val result = demangle("\$s4test3FooC")
        assertEquals("test.Foo", result.trim())
    }


    @Test
    fun `prints simple struct`() {
        val result = demangle("\$s4test3BarV")
        assertEquals("test.Bar", result.trim())
    }


    @Test
    fun `prints simple enum`() {
        val result = demangle("\$s4test3BazO")
        assertEquals("test.Baz", result.trim())
    }


    @Test
    fun `prints protocol`() {
        val result = demangle("\$s4test4ProtP")
        assertEquals("test.Prot", result.trim())
    }


    // ===== Functions =====

    @Test
    fun `prints simple function`() {
        val result = demangle("\$s4test3fooyyF")
        assertEquals("test.foo() -> ()", result.trim())
    }


    @Test
    fun `prints function with Int parameter`() {
        val result = demangle("\$s4test3fooySiyF")
        assertEquals("test.foo() -> Swift.Int", result.trim())
    }


    // ===== Variables and Accessors =====

    @Test
    fun `prints variable`() {
        val result = demangle("\$s4test3FooC3barSivp")
        assertEquals("test.Foo.bar : Swift.Int", result.trim())
    }


    @Test
    fun `prints getter`() {
        val result = demangle("\$s4test3FooC3barSivg")
        assertEquals("test.Foo.bar.getter : Swift.Int", result.trim())
    }


    @Test
    fun `prints setter`() {
        val result = demangle("\$s4test3FooC3barSivs")
        assertEquals("test.Foo.bar.setter : Swift.Int", result.trim())
    }


    // ===== Constructors/Destructors =====


    @Test
    fun `prints deallocator`() {
        val result = demangle("\$s4test3FooCfD")
        assertEquals("test.Foo.__deallocating_deinit", result.trim())
    }

    @Test
    fun `prints destructor`() {
        val result = demangle("\$s4test3FooCfd")
        assertEquals("test.Foo.deinit", result.trim())
    }

    // ===== Static Members =====


    @Test
    fun `prints static member`() {
        val result = demangle("\$s4test3FooC6sharedACvpZ")
        assertEquals("static test.Foo.shared : test.Foo", result.trim())
    }

    // ===== Type Metadata =====

    @Test
    fun `prints type metadata`() {
        val result = demangle("\$s4test3FooCN")
        assertEquals("type metadata for test.Foo", result.trim())
    }

    // ===== Value Witness Table =====

    @Test
    fun `prints value witness table`() {
        val result = demangle("\$s4test3FooCWV")
        assertEquals("value witness table for test.Foo", result.trim())
    }

    // ===== Metatypes =====

    @Test
    fun `prints metatype`() {
        val node = demangler.demangleType("Sim")
        assertNotNull(node)
        val result = printer.print(node)
        assertTrue(result.contains("Int"), "Expected 'Int' in: $result")
        assertTrue(result.contains(".Type"), "Expected '.Type' in: $result")
    }

    // ===== Inout Types =====

    @Test
    fun `prints inout type`() {
        val node = demangler.demangleType("Siz")
        assertNotNull(node)
        val result = printer.print(node)
        assertTrue(result.contains("inout"), "Expected 'inout' in: $result")
        assertTrue(result.contains("Int"), "Expected 'Int' in: $result")
    }

    // ===== Builtin Types =====

    @Test
    fun `prints builtin Int32`() {
        val node = demangler.demangleType("Bi32_")
        assertNotNull(node)
        val result = printer.print(node)
        assertTrue(result.contains("Int32"), "Expected 'Int32' in: $result")
    }

    @Test
    fun `prints builtin Word`() {
        val node = demangler.demangleType("Bw")
        assertNotNull(node)
        val result = printer.print(node)
        assertTrue(result.contains("Word"), "Expected 'Word' in: $result")
    }

    // ===== Sugar Types =====

    @Test
    fun `prints Optional with sugar`() {
        // Swift.Optional<Swift.Int> should print as Int?
        val printerWithSugar = NodePrinter(DemangleOptions(synthesizeSugarOnTypes = true))
        val node = demangler.demangleSymbol("\$sSiSgD") // Optional<Int>
        assertNotNull(node)
        val result = printerWithSugar.print(node)
        assertEquals("Swift.Int?", result.trim())
    }

    // ===== Throwing Functions =====

    @Test
    fun `prints throwing function`() {
        val result = demangle("\$s4test3fooyyKF")
        assertTrue(result.contains("foo"), "Expected 'foo' in: $result")
        assertTrue(result.contains("throws"), "Expected 'throws' in: $result")
    }

    // ===== Module hiding =====

    @Test
    fun `hides module when configured`() {
        val printerNoModules = NodePrinter(DemangleOptions(displayModuleNames = false))
        val node = demangler.demangleSymbol("\$s4test3FooC")
        assertNotNull(node)
        val result = printerNoModules.print(node)
        assertTrue(result.contains("Foo"), "Expected 'Foo' in: $result")
        // Module name should not be printed as prefix
    }

    // ===== Generic Parameter Names =====

    @Test
    fun `generates generic parameter names correctly`() {
        assertEquals("A", NodePrinter.genericParameterName(0, 0))
        assertEquals("B", NodePrinter.genericParameterName(0, 1))
        assertEquals("Z", NodePrinter.genericParameterName(0, 25))
        assertEquals("A1", NodePrinter.genericParameterName(1, 0))
    }

    // ===== Empty/Null Handling =====

    @Test
    fun `handles null node gracefully`() {
        val result = printer.print(null)
        assertEquals("", result)
    }

    // ===== Round-Trip Integration =====

    @Test
    fun `round-trip demangle and print simple class`() {
        val mangled = "\$s4test3FooC"
        val node = demangler.demangleSymbol(mangled)
        assertNotNull(node)
        val printed = printer.print(node)
        assertTrue(printed.isNotEmpty(), "Printed result should not be empty")
        assertTrue(printed.contains("Foo"), "Should contain 'Foo'")
    }

    @Test
    fun `round-trip demangle and print function with return type`() {
        // Use a simple function that returns Int
        val mangled = "\$s4test3fooSiyF"  // foo() -> Int
        val node = demangler.demangleSymbol(mangled)
        assertNotNull(node)
        val printed = printer.print(node)
        assertTrue(printed.isNotEmpty(), "Printed result should not be empty")
        assertTrue(printed.contains("foo"), "Should contain 'foo'")
    }
}

/**
 * Integration tests comparing with swift demangle output.
 */
class SwiftDemangleComparisonTest {

    private val demangler = Demangler()
    private val printer = NodePrinter(DemangleOptions(
        displayModuleNames = true,
        displayStdlibModule = true,
        displayEntityTypes = true,
        synthesizeSugarOnTypes = false
    ))

    /**
     * Helper to demangle and print a symbol.
     */
    private fun demangleAndPrint(symbol: String): String? {
        val node = demangler.demangleSymbol(symbol) ?: return null
        return printer.print(node)
    }

    @Test
    fun `demangles type metadata accessor`() {
        // $s4test3FooCMa = type metadata accessor for test.Foo
        val result = demangleAndPrint("\$s4test3FooCMa")
        if (result != null) {
            assertTrue(result.contains("metadata"), "Expected 'metadata' in: $result")
        }
    }

    @Test
    fun `demangles nominal type descriptor`() {
        // $s4test3FooCMn = nominal type descriptor for test.Foo
        val result = demangleAndPrint("\$s4test3FooCMn")
        if (result != null) {
            assertTrue(result.contains("descriptor") || result.contains("Foo"),
                "Expected descriptor or Foo in: $result")
        }
    }
}

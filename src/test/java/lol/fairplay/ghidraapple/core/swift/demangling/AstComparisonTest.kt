package lol.fairplay.ghidraapple.core.swift.demangling

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Disabled
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests that verify our demangled AST matches Swift's `swift demangle -expand` output.
 */
class AstComparisonTest {

    /**
     * Check if swift demangle is available on this system.
     */
    private fun swiftDemangleAvailable(): Boolean {
        return try {
            val process = ProcessBuilder("swift", "demangle", "-expand", "\$s4test3fooyyF")
                .redirectErrorStream(true)
                .start()
            process.waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    @Test
    fun `parser correctly parses simple function`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        val result = AstComparator.compareSymbol("\$s4test3fooyyF")
        result.printReport()

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
    }

    @Test
    fun `parser correctly parses structure`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        val result = AstComparator.compareSymbol("\$s4test3FooVMn")
        result.printReport()

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
    }

    @Test
    fun `test SwiftExpandParser directly`() {
        // Test parsing without needing swift binary
        val expandOutput = """
            Demangling for ${'$'}s4test3fooyyF
            kind=Global
              kind=Function
                kind=Module, text="test"
                kind=Identifier, text="foo"
                kind=Type
                  kind=FunctionType
                    kind=ArgumentTuple
                      kind=Type
                        kind=Tuple
                    kind=ReturnType
                      kind=Type
                        kind=Tuple
            ${'$'}s4test3fooyyF ---> test.foo() -> ()
        """.trimIndent()

        val parsed = SwiftExpandParser.parse(expandOutput)

        assertTrue(parsed != null, "Should parse successfully")
        assertEquals("Global", parsed!!.kind)
        assertEquals(1, parsed.children.size)
        assertEquals("Function", parsed.children[0].kind)
        assertEquals(3, parsed.children[0].children.size)

        // Check Module child
        val module = parsed.children[0].children[0]
        assertEquals("Module", module.kind)
        assertEquals("test", module.text)

        // Check Identifier child
        val identifier = parsed.children[0].children[1]
        assertEquals("Identifier", identifier.kind)
        assertEquals("foo", identifier.text)

        println("Parsed tree:")
        println(parsed.format())
    }

    @Test
    fun `test parsing node with index`() {
        val expandOutput = """
            kind=Global
              kind=Number, index=42
        """.trimIndent()

        val parsed = SwiftExpandParser.parse(expandOutput)

        assertTrue(parsed != null)
        assertEquals("Global", parsed!!.kind)
        assertEquals(1, parsed.children.size)
        assertEquals("Number", parsed.children[0].kind)
        assertEquals(42L, parsed.children[0].index)
    }

    @Test
    fun `test TreeComparator matches identical trees`() {
        val demangler = Demangler()
        val ourNode = demangler.demangleSymbol("\$s4test3fooyyF")

        // Create a matching ParsedNode manually
        val swiftNode = SwiftExpandParser.ParsedNode("Global").apply {
            children.add(SwiftExpandParser.ParsedNode("Function").apply {
                children.add(SwiftExpandParser.ParsedNode("Module", text = "test"))
                children.add(SwiftExpandParser.ParsedNode("Identifier", text = "foo"))
                children.add(SwiftExpandParser.ParsedNode("Type").apply {
                    children.add(SwiftExpandParser.ParsedNode("FunctionType").apply {
                        children.add(SwiftExpandParser.ParsedNode("ArgumentTuple").apply {
                            children.add(SwiftExpandParser.ParsedNode("Type").apply {
                                children.add(SwiftExpandParser.ParsedNode("Tuple"))
                            })
                        })
                        children.add(SwiftExpandParser.ParsedNode("ReturnType").apply {
                            children.add(SwiftExpandParser.ParsedNode("Type").apply {
                                children.add(SwiftExpandParser.ParsedNode("Tuple"))
                            })
                        })
                    })
                })
            })
        }

        val results = TreeComparator.compare(ourNode, swiftNode)
        println(TreeComparator.summarize(results))

        // Should have no mismatches
        val mismatches = results.filterIsInstance<TreeComparator.ComparisonResult.Mismatch>()
        assertTrue(mismatches.isEmpty(), "Should have no mismatches, but got: ${mismatches.map { "${it.path}: ${it.difference}" }}")
    }

    @Test
    fun `test TreeComparator detects kind mismatch`() {
        val demangler = Demangler()
        val ourNode = demangler.demangleSymbol("\$s4test3fooyyF")

        // Create a tree with wrong kind
        val swiftNode = SwiftExpandParser.ParsedNode("WrongKind")

        val results = TreeComparator.compare(ourNode, swiftNode)
        println(TreeComparator.summarize(results))

        val mismatches = results.filterIsInstance<TreeComparator.ComparisonResult.Mismatch>()
        assertTrue(mismatches.any { it.difference is TreeComparator.ComparisonResult.Difference.KindMismatch })
    }

    @Test
    @Disabled("Run manually to compare against swift demangle")
    fun `bulk comparison against swift demangle`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Read symbols from demangler_output.txt
        val file = File("demangler_output.txt")
        if (!file.exists()) {
            println("demangler_output.txt not found, skipping bulk test")
            return
        }

        val symbols = file.readLines()
            .filter { it.startsWith("Demangling for ") }
            .map { it.removePrefix("Demangling for ").trim() }
            .take(100) // Limit for faster testing

        println("Comparing ${symbols.size} symbols...")

        val stats = AstComparator.compareSymbols(symbols)
        stats.printSummary()

        // Print first few mismatches for debugging
        val mismatches = stats.getMismatches()
        if (mismatches.isNotEmpty()) {
            println("\nFirst 5 mismatches:")
            mismatches.take(5).forEach { it.printReport() }
        }
    }

    @Test
    // @Disabled("Run manually for detailed single-symbol debugging")
    fun `debug single symbol comparison`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        val symbol = "_\$sypSgWOhTm"
        val result = AstComparator.compareSymbol(symbol)
        result.printReport()
    }

    @Test
    fun `AST matches for nested generic type Dictionary Keys`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: Swift.Dictionary.keys.getter : [A : B].Keys
        // Tests nested type where generics belong to parent (Dictionary), not child (Keys)
        val symbol = "\$sSD4keysSD4KeysVyxq__Gvg"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match Swift's output. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for protocol requirements base descriptor`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: $sSKTL -> protocol requirements base descriptor for Swift.BidirectionalCollection
        val symbol = "\$sSKTL"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for type metadata demangling cache`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: $ss5Error_pMD -> demangling cache variable for type metadata for Swift.Error
        val symbol = "\$ss5Error_pMD"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for extension on protocol with nested generic params`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: BinaryFloatingPoint extension init - tests generic param depth indexing
        val symbol = "\$sSBsEyxqd__cSBRd__lufC"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for NSFastEnumerationIterator next`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: Foundation.NSFastEnumerationIterator.next() -> Any?
        val symbol = "\$s10Foundation25NSFastEnumerationIteratorV4nextypSgyF"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match Swift's output. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for Combine Publishers CombineLatest init`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: Combine.Publishers.CombineLatest.init
        val symbol = "\$s7Combine10PublishersO0A6LatestVyAEy_xq_Gx_q_tcfC"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match Swift's output. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for any existential type descriptor`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: _$sypN -> type metadata for Any (protocol existential)
        val symbol = "_\$sypN"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match Swift's output. Differences: ${TreeComparator.summarize(result.differences)}")
    }

    @Test
    fun `AST matches for outlined init with take of Any`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        // Symbol: $sypWOb -> outlined init with take of Any
        val symbol = "\$sypWOb"
        val result = AstComparator.compareSymbol(symbol)

        assertTrue(result.swiftParsed, "Swift should parse this symbol")
        assertTrue(result.oursParsed, "We should parse this symbol")
        assertTrue(result.matches, "AST should match Swift's output. Differences: ${TreeComparator.summarize(result.differences)}")
    }
}

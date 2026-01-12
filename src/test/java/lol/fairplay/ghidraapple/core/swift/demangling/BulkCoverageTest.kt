package lol.fairplay.ghidraapple.core.swift.demangling

import java.io.File
import kotlin.test.Test

/**
 * Bulk test that runs the demangler against all ~5000 symbols in demangler_output.txt
 * and reports pass/fail statistics.
 */
class BulkCoverageTest {

    private val demangler = Demangler()

    data class TestCase(val symbol: String, val expectedOutput: String)

    private fun loadTestCases(): List<TestCase> {
        // Try multiple locations
        val possiblePaths = listOf(
            "demangler_output.txt",
            "../demangler_output.txt",
            "../../demangler_output.txt",
            System.getProperty("user.dir") + "/demangler_output.txt"
        )
        val file = possiblePaths.map { File(it) }.firstOrNull { it.exists() }
        if (file == null) {
            println("demangler_output.txt not found in any of: $possiblePaths")
            println("Current dir: ${System.getProperty("user.dir")}")
            return emptyList()
        }
        println("Loading test cases from: ${file.absolutePath}")

        val testCases = mutableListOf<TestCase>()
        val lines = file.readLines()

        var i = 0
        var currentInput: String? = null

        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("Demangling for ")) {
                currentInput = line.substring("Demangling for ".length)
                i++

                // Skip the tree structure (lines starting with "kind=" or whitespace+kind=)
                while (i < lines.size && (lines[i].trimStart().startsWith("kind=") || lines[i].isBlank())) {
                    i++
                }

                // Next non-empty line that doesn't start with "Demangling for" is the expected output
                if (i < lines.size && !lines[i].startsWith("Demangling for")) {
                    val expectedOutput = lines[i].trim()
                    if (currentInput != null && expectedOutput.isNotEmpty()) {
                        testCases.add(TestCase(currentInput, expectedOutput))
                    }
                    i++
                }
            } else {
                i++
            }
        }

        return testCases
    }

    @Test
    fun `bulk coverage test`() {
        val testCases = loadTestCases()
        if (testCases.isEmpty()) {
            println("No test cases found - demangler_output.txt missing or empty")
            return
        }

        var passed = 0
        var failed = 0
        var partialSuccess = 0
        val failedSymbols = mutableListOf<String>()
        val failureCategories = mutableMapOf<String, Int>()

        for (testCase in testCases) {
            val result = demangler.demangleSymbol(testCase.symbol)
            if (result != null) {
                passed++
            } else {
                failed++
                if (failedSymbols.size < 20) {
                    failedSymbols.add(testCase.symbol)
                }
                // Categorize failure by expected output pattern
                val category = categorizeExpectedOutput(testCase.expectedOutput)
                failureCategories[category] = (failureCategories[category] ?: 0) + 1

                // Check if partial parsing yields useful results
                val partialResult = demangler.demangleSymbolPartial(testCase.symbol)
                if (partialResult != null && partialResult.numChildren > 1) {
                    // More than just the unparsed marker - we got something useful
                    partialSuccess++
                }
            }
        }

        val total = passed + failed
        val successRate = if (total > 0) (passed * 100.0 / total) else 0.0
        val partialRate = if (failed > 0) (partialSuccess * 100.0 / failed) else 0.0

        println("=" .repeat(60))
        println("BULK COVERAGE TEST RESULTS")
        println("=" .repeat(60))
        println("Total test cases: $total")
        println("Passed (parsed): $passed")
        println("Failed (null):   $failed")
        println("Success rate:    ${"%.1f".format(successRate)}%")
        println("=" .repeat(60))
        println("Partial parsing (of failed symbols):")
        println("  Useful partial: $partialSuccess / $failed (${"%.1f".format(partialRate)}%)")
        println("=" .repeat(60))

        println("\nFailure categories (by expected output type):")
        failureCategories.entries.sortedByDescending { it.value }.forEach { (category, count) ->
            println("  %-40s %4d".format(category, count))
        }

        if (failedSymbols.isNotEmpty()) {
            println("\nFirst ${failedSymbols.size} failed symbols:")
            failedSymbols.forEach { println("  $it") }
        }

        // Show some partial parsing examples
        val partialExamples = testCases
            .filter { demangler.demangleSymbol(it.symbol) == null }
            .mapNotNull { tc ->
                val partial = demangler.demangleSymbolPartial(tc.symbol)
                if (partial != null && partial.numChildren > 1) tc.symbol to partial else null
            }
            .take(3)
        if (partialExamples.isNotEmpty()) {
            println("\nSample partial parsing results:")
            partialExamples.forEach { (symbol, node) ->
                println("  Symbol: $symbol")
                println("  Partial tree:")
                println(node.expand().lines().joinToString("\n") { "    $it" })
                println()
            }
        }
    }

    private fun categorizeExpectedOutput(expected: String): String {
        return when {
            expected.contains(".init(") -> "init/allocator"
            expected.contains("method descriptor") -> "method descriptor (Tq)"
            expected.contains("associated conformance descriptor") -> "assoc conformance (Tn)"
            expected.contains("opaque type descriptor") -> "opaque type descriptor"
            expected.contains("async") && expected.contains("throws") -> "async throws function"
            expected.contains("where") -> "generic where clause"
            expected.contains("@autoclosure") -> "autoclosure"
            expected.contains("some") -> "opaque return type"
            expected.contains("specialized") -> "specialization"
            expected.contains("vararg") || expected.contains("...") -> "variadic"
            expected.contains("extension in") -> "extension"
            expected.contains("default argument") -> "default argument"
            expected.contains("outlined") -> "outlined function"
            expected.contains("protocol requirements base descriptor") -> "protocol requirements descriptor"
            expected.contains("base conformance descriptor") -> "base conformance descriptor"
            else -> "other"
        }
    }
}

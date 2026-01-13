package lol.fairplay.ghidraapple.core.swift.demangling

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import java.io.File
import java.util.stream.Stream
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Dynamic test factory that generates individual AST comparison tests for each symbol.
 * Each symbol becomes its own test case, providing granular pass/fail reporting.
 */
@Execution(ExecutionMode.CONCURRENT)
class BulkAstComparisonTest {

    companion object {
        private val demangler = Demangler()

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

        private fun loadSymbols(): List<String> {
            val file = File("demangler_output.txt")
            if (!file.exists()) return emptyList()

            return file.readLines()
                .filter { it.startsWith("Demangling for ") }
                .map { it.removePrefix("Demangling for ").trim() }
        }

        /**
         * Get symbols that we can successfully parse.
         */
        fun getParsableSymbols(): List<String> {
            return loadSymbols().filter { symbol ->
                try {
                    demangler.demangleSymbol(symbol) != null
                } catch (e: Exception) {
                    false
                }
            }
        }
    }

    /**
     * Generates a dynamic test for each symbol we can parse.
     * Each test compares our AST against Swift's AST.
     */
    @TestFactory
    fun `AST comparison tests`(): Stream<DynamicTest> {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        val symbols = getParsableSymbols()
        assumeTrue(symbols.isNotEmpty(), "No symbols found in demangler_output.txt")

        return symbols.stream().map { symbol ->
            DynamicTest.dynamicTest(formatTestName(symbol)) {
                runAstComparison(symbol)
            }
        }
    }

    /**
     * Format a readable test name from the mangled symbol.
     * Truncates very long symbols and removes the leading _$ prefix.
     */
    private fun formatTestName(symbol: String): String {
        val cleaned = symbol
            .removePrefix("_")
            .removePrefix("\$s")
            .removePrefix("\$S")

        return if (cleaned.length > 80) {
            cleaned.take(77) + "..."
        } else {
            cleaned
        }
    }

    /**
     * Run AST comparison for a single symbol.
     * Fails the test if ASTs don't match.
     */
    private fun runAstComparison(symbol: String) {
        val result = AstComparator.compareSymbol(symbol)

        when {
            result.parseError != null -> {
                fail("Parse error: ${result.parseError}")
            }
            !result.swiftParsed -> {
                // Swift couldn't parse it - skip (not a failure on our part)
                assumeTrue(false, "Swift demangle failed for this symbol")
            }
            !result.oursParsed -> {
                fail("Our parser failed but Swift succeeded.\nSwift tree:\n${result.swiftNode?.format()}")
            }
            !result.matches -> {
                val summary = TreeComparator.summarize(result.differences)
                fail(buildString {
                    appendLine("AST mismatch")
                    appendLine()
                    appendLine(summary)
                    appendLine()
                    appendLine("Swift tree:")
                    appendLine(result.swiftNode?.format())
                    appendLine()
                    appendLine("Our tree:")
                    appendLine(result.ourNode?.expand())
                })
            }
            else -> {
                // Success - trees match
                assertTrue(result.matches)
            }
        }
    }
}

/**
 * Separate test class for summary statistics (not dynamic tests).
 */
class AstComparisonSummaryTest {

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

    @org.junit.jupiter.api.Test
    fun `print AST comparison summary`() {
        assumeTrue(swiftDemangleAvailable(), "swift demangle not available")

        val symbols = BulkAstComparisonTest.getParsableSymbols()
        assumeTrue(symbols.isNotEmpty(), "No symbols found")

        println("Comparing ${symbols.size} parsable symbols...")

        var exactMatches = 0
        var mismatches = 0
        var swiftFailed = 0
        var oursFailed = 0

        val mismatchExamples = mutableListOf<AstComparator.SymbolComparisonResult>()

        for ((idx, symbol) in symbols.withIndex()) {
            if (idx % 500 == 0 && idx > 0) {
                println("  Progress: $idx / ${symbols.size}")
            }

            val result = AstComparator.compareSymbol(symbol)

            when {
                !result.swiftParsed -> swiftFailed++
                !result.oursParsed -> oursFailed++
                result.matches -> exactMatches++
                else -> {
                    mismatches++
                    if (mismatchExamples.size < 5) {
                        mismatchExamples.add(result)
                    }
                }
            }
        }

        println()
        println("=" .repeat(80))
        println("AST COMPARISON SUMMARY")
        println("-".repeat(80))
        println("Total parsable symbols: ${symbols.size}")
        println("Exact AST matches:      $exactMatches (${String.format("%.1f", 100.0 * exactMatches / symbols.size)}%)")
        println("AST mismatches:         $mismatches (${String.format("%.1f", 100.0 * mismatches / symbols.size)}%)")
        println("Swift parse failures:   $swiftFailed")
        println("Our parse failures:     $oursFailed")
        println("=" .repeat(80))

        if (mismatchExamples.isNotEmpty()) {
            println()
            println("Example mismatches:")
            for (example in mismatchExamples) {
                println()
                example.printReport()
            }
        }

        // Categorize mismatches
        if (mismatches > 0) {
            println()
            println("Analyzing mismatch patterns...")

            val sampleSize = minOf(100, mismatches)
            val sampleMismatches = symbols
                .asSequence()
                .map { AstComparator.compareSymbol(it) }
                .filter { it.bothParsed && !it.matches }
                .take(sampleSize)
                .toList()

            val diffCategories = mutableMapOf<String, Int>()
            val kindMismatches = mutableMapOf<String, Int>()

            for (result in sampleMismatches) {
                val firstDiff = result.differences
                    .filterIsInstance<TreeComparator.ComparisonResult.Mismatch>()
                    .firstOrNull()

                if (firstDiff != null) {
                    val category = when (val diff = firstDiff.difference) {
                        is TreeComparator.ComparisonResult.Difference.KindMismatch -> {
                            val key = "${diff.expected} -> ${diff.actual}"
                            kindMismatches[key] = (kindMismatches[key] ?: 0) + 1
                            "kind"
                        }
                        is TreeComparator.ComparisonResult.Difference.TextMismatch -> "text"
                        is TreeComparator.ComparisonResult.Difference.IndexMismatch -> "index"
                        is TreeComparator.ComparisonResult.Difference.ChildCountMismatch -> "child_count"
                        is TreeComparator.ComparisonResult.Difference.MissingNode -> "missing_node"
                        is TreeComparator.ComparisonResult.Difference.ExtraNode -> "extra_node"
                        is TreeComparator.ComparisonResult.Difference.NullNode -> "null"
                    }
                    diffCategories[category] = (diffCategories[category] ?: 0) + 1
                }
            }

            println()
            println("Mismatch categories (from $sampleSize samples):")
            for ((category, count) in diffCategories.entries.sortedByDescending { it.value }) {
                println("  $category: $count (${String.format("%.0f", 100.0 * count / sampleSize)}%)")
            }

            if (kindMismatches.isNotEmpty()) {
                println()
                println("Top kind mismatches:")
                for ((key, count) in kindMismatches.entries.sortedByDescending { it.value }.take(10)) {
                    println("  $key: $count")
                }
            }
        }
    }
}

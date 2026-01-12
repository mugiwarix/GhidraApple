package lol.fairplay.ghidraapple.core.swift.demangling

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Utility to compare our demangler's node tree output with `swift demangle -expand`.
 * This helps verify that we're parsing symbols correctly even if text rendering differs.
 *
 * Usage:
 *   Run the main function and pass symbols via stdin, one per line.
 *   Or call compareSymbol() directly with a symbol string.
 */
object ExpandCompare {

    private val demangler = Demangler()

    /**
     * Get the expanded node tree from `swift demangle -expand`.
     * Returns null if swift demangle is not available or fails.
     */
    fun getSwiftExpand(symbol: String): String? {
        return try {
            val process = ProcessBuilder("swift", "demangle", "-expand", symbol)
                .redirectErrorStream(true)
                .start()

            val output = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readText()
            }

            val exitCode = process.waitFor()
            if (exitCode != 0) return null

            // Extract just the tree portion (skip the header line and the final demangled name)
            val lines = output.lines()
            if (lines.size < 2) return null

            // Skip "Demangling for ..." header and final "symbol ---> demangled" line
            val treeLines = lines.drop(1).dropLast(1)
            treeLines.joinToString("\n")
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Get our expanded node tree.
     * Returns null if demangling fails.
     */
    fun getOurExpand(symbol: String): String? {
        val result = demangler.demangleSymbol(symbol) ?: return null
        return result.expand().trimEnd()
    }

    /**
     * Compare our output with Swift's output.
     * Returns a CompareResult with match status and both outputs.
     */
    fun compareSymbol(symbol: String): CompareResult {
        val swiftExpand = getSwiftExpand(symbol)
        val ourExpand = getOurExpand(symbol)

        return CompareResult(
            symbol = symbol,
            swiftExpand = swiftExpand,
            ourExpand = ourExpand,
            matches = swiftExpand != null && ourExpand != null && normalizeExpand(swiftExpand) == normalizeExpand(ourExpand)
        )
    }

    /**
     * Normalize expanded output for comparison.
     * Handles minor formatting differences that don't affect semantics.
     */
    private fun normalizeExpand(expand: String): String {
        return expand.lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    data class CompareResult(
        val symbol: String,
        val swiftExpand: String?,
        val ourExpand: String?,
        val matches: Boolean
    ) {
        fun printReport() {
            println("=" .repeat(80))
            println("Symbol: $symbol")
            println("-".repeat(80))

            when {
                swiftExpand == null && ourExpand == null -> {
                    println("BOTH FAILED: Neither swift nor our demangler could parse this symbol")
                }
                swiftExpand == null -> {
                    println("SWIFT FAILED (but we succeeded):")
                    println("Our output:")
                    println(ourExpand)
                }
                ourExpand == null -> {
                    println("WE FAILED (but swift succeeded):")
                    println("Swift output:")
                    println(swiftExpand)
                }
                matches -> {
                    println("✓ MATCH")
                    println(ourExpand)
                }
                else -> {
                    println("✗ MISMATCH")
                    println()
                    println("Swift output:")
                    println(swiftExpand)
                    println()
                    println("Our output:")
                    println(ourExpand)
                    println()
                    println("Diff:")
                    printDiff(swiftExpand, ourExpand)
                }
            }
            println()
        }

        private fun printDiff(swift: String, ours: String) {
            val swiftLines = swift.lines()
            val ourLines = ours.lines()
            val maxLines = maxOf(swiftLines.size, ourLines.size)

            for (i in 0 until maxLines) {
                val swiftLine = swiftLines.getOrNull(i) ?: "<missing>"
                val ourLine = ourLines.getOrNull(i) ?: "<missing>"
                if (swiftLine != ourLine) {
                    println("  Line ${i + 1}:")
                    println("    Swift: $swiftLine")
                    println("    Ours:  $ourLine")
                }
            }
        }
    }
}

/**
 * Main entry point for command-line usage.
 * Pass symbols as arguments, or pipe them via stdin.
 */
fun main(args: Array<String>) {
    val symbols = if (args.isNotEmpty()) {
        args.toList()
    } else {
        // Read from stdin
        generateSequence(::readLine).toList()
    }

    if (symbols.isEmpty()) {
        println("Usage: ExpandCompare <symbol1> [symbol2] ...")
        println("   or: echo 'symbol' | ExpandCompare")
        return
    }

    var matches = 0
    var mismatches = 0
    var swiftFailed = 0
    var weFailed = 0
    var bothFailed = 0

    for (symbol in symbols) {
        if (symbol.isBlank()) continue

        val result = ExpandCompare.compareSymbol(symbol)
        result.printReport()

        when {
            result.swiftExpand == null && result.ourExpand == null -> bothFailed++
            result.swiftExpand == null -> swiftFailed++
            result.ourExpand == null -> weFailed++
            result.matches -> matches++
            else -> mismatches++
        }
    }

    if (symbols.size > 1) {
        println("=" .repeat(80))
        println("SUMMARY")
        println("-".repeat(80))
        println("  Matches:      $matches")
        println("  Mismatches:   $mismatches")
        println("  We failed:    $weFailed")
        println("  Swift failed: $swiftFailed")
        println("  Both failed:  $bothFailed")
        println("  Total:        ${symbols.size}")
    }
}

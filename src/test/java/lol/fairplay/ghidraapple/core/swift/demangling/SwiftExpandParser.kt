package lol.fairplay.ghidraapple.core.swift.demangling

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Parses the output of `swift demangle -expand` into a tree structure.
 * This allows structural comparison against our Node tree rather than string comparison.
 *
 * Example input:
 * ```
 * Demangling for $s4test3fooyyF
 * kind=Global
 *   kind=Function
 *     kind=Module, text="test"
 *     kind=Identifier, text="foo"
 *     kind=Type
 *       kind=FunctionType
 *         kind=ArgumentTuple
 *           kind=Type
 *             kind=Tuple
 *         kind=ReturnType
 *           kind=Type
 *             kind=Tuple
 * $s4test3fooyyF ---> test.foo() -> ()
 * ```
 */
object SwiftExpandParser {

    /**
     * Represents a parsed node from Swift's expand output.
     */
    data class ParsedNode(
        val kind: String,
        val text: String? = null,
        val index: Long? = null,
        val children: MutableList<ParsedNode> = mutableListOf()
    ) {
        /**
         * Returns a formatted string representation matching the expand format.
         */
        fun format(indent: Int = 0): String = buildString {
            append("  ".repeat(indent))
            append("kind=$kind")
            if (text != null) append(", text=\"$text\"")
            if (index != null) append(", index=$index")
            appendLine()
            for (child in children) {
                append(child.format(indent + 1))
            }
        }

        /**
         * Counts total nodes in this tree.
         */
        fun nodeCount(): Int = 1 + children.sumOf { it.nodeCount() }
    }

    /**
     * Parses the raw output from `swift demangle -expand`.
     * Returns the root ParsedNode, or null if parsing fails.
     */
    fun parse(expandOutput: String): ParsedNode? {
        val lines = expandOutput.lines()
        if (lines.isEmpty()) return null

        // Find the AST lines (skip header "Demangling for ..." and footer "symbol ---> ...")
        val astLines = extractAstLines(lines)
        if (astLines.isEmpty()) return null

        return parseLines(astLines)
    }

    /**
     * Runs `swift demangle -expand` and parses the output.
     * Returns null if swift demangle fails or is not available.
     */
    fun parseSymbol(symbol: String): ParsedNode? {
        val output = runSwiftDemangle(symbol) ?: return null
        return parse(output)
    }

    /**
     * Runs `swift demangle -expand` and returns the raw output.
     */
    fun runSwiftDemangle(symbol: String): String? {
        return try {
            val process = ProcessBuilder("swift", "demangle", "-expand", symbol)
                .redirectErrorStream(true)
                .start()

            val output = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readText()
            }

            val exitCode = process.waitFor()
            if (exitCode != 0) null else output
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Extracts just the AST lines from the full swift demangle output.
     */
    private fun extractAstLines(lines: List<String>): List<String> {
        // Skip header line "Demangling for ..."
        val startIdx = lines.indexOfFirst { it.trimStart().startsWith("kind=") }
        if (startIdx < 0) return emptyList()

        // Find footer line "symbol ---> ..." or end
        val endIdx = lines.indexOfFirst { it.contains(" ---> ") }

        return if (endIdx > startIdx) {
            lines.subList(startIdx, endIdx)
        } else {
            lines.subList(startIdx, lines.size)
        }.filter { it.isNotBlank() }
    }

    /**
     * Parses AST lines into a tree structure based on indentation.
     */
    private fun parseLines(lines: List<String>): ParsedNode? {
        if (lines.isEmpty()) return null

        // Parse first line as root
        val (rootIndent, rootNode) = parseLine(lines[0]) ?: return null

        // Stack to track parent nodes at each indent level
        // Stack entry: (indent level, node)
        val stack = mutableListOf<Pair<Int, ParsedNode>>()
        stack.add(rootIndent to rootNode)

        for (i in 1 until lines.size) {
            val (indent, node) = parseLine(lines[i]) ?: continue

            // Pop stack until we find the parent (node with smaller indent)
            while (stack.size > 1 && stack.last().first >= indent) {
                stack.removeLast()
            }

            // Add as child of current parent
            stack.last().second.children.add(node)

            // Push this node onto stack
            stack.add(indent to node)
        }

        return rootNode
    }

    /**
     * Parses a single line into (indent level, ParsedNode).
     * Line format: `  kind=NodeKind[, text="value"][, index=N]`
     */
    private fun parseLine(line: String): Pair<Int, ParsedNode>? {
        // Count leading spaces for indent level
        val indent = line.takeWhile { it == ' ' }.length / 2

        val content = line.trimStart()
        if (!content.startsWith("kind=")) return null

        // Parse: kind=NodeKind[, text="value"][, index=N]
        val kindEnd = content.indexOfAny(charArrayOf(',', '\n', '\r')).let { if (it < 0) content.length else it }
        val kind = content.substring(5, kindEnd) // Skip "kind="

        var text: String? = null
        var index: Long? = null

        // Parse optional text="value"
        val textMatch = Regex(""", text="([^"]*)"""").find(content)
        if (textMatch != null) {
            text = textMatch.groupValues[1]
        }

        // Parse optional index=N
        val indexMatch = Regex(""", index=(-?\d+)""").find(content)
        if (indexMatch != null) {
            index = indexMatch.groupValues[1].toLongOrNull()
        }

        return indent to ParsedNode(kind, text, index)
    }
}

/**
 * Compares our Node tree against a ParsedNode tree from Swift.
 */
object TreeComparator {

    /**
     * Result of comparing two trees.
     */
    sealed class ComparisonResult {
        data object Match : ComparisonResult()

        data class Mismatch(
            val path: String,
            val difference: Difference
        ) : ComparisonResult()

        sealed class Difference {
            data class KindMismatch(val expected: String, val actual: String) : Difference()
            data class TextMismatch(val expected: String?, val actual: String?) : Difference()
            data class IndexMismatch(val expected: Long?, val actual: Long?) : Difference()
            data class ChildCountMismatch(val expected: Int, val actual: Int) : Difference()
            data class MissingNode(val expected: String) : Difference()
            data class ExtraNode(val actual: String) : Difference()
            data object NullNode : Difference()
        }
    }

    /**
     * Compares our Node against Swift's ParsedNode.
     * Returns a list of all differences found.
     */
    fun compare(ours: Node?, swift: SwiftExpandParser.ParsedNode?): List<ComparisonResult> {
        val results = mutableListOf<ComparisonResult>()
        compareRecursive(ours, swift, "root", results)
        return results
    }

    /**
     * Compares and returns true if trees match exactly.
     */
    fun matches(ours: Node?, swift: SwiftExpandParser.ParsedNode?): Boolean {
        val results = compare(ours, swift)
        return results.all { it is ComparisonResult.Match }
    }

    /**
     * Gets a summary of comparison results.
     */
    fun summarize(results: List<ComparisonResult>): String = buildString {
        val mismatches = results.filterIsInstance<ComparisonResult.Mismatch>()
        if (mismatches.isEmpty()) {
            appendLine("Trees match exactly")
        } else {
            appendLine("Found ${mismatches.size} difference(s):")
            for (mismatch in mismatches.take(10)) {
                appendLine("  ${mismatch.path}: ${describeDifference(mismatch.difference)}")
            }
            if (mismatches.size > 10) {
                appendLine("  ... and ${mismatches.size - 10} more")
            }
        }
    }

    private fun describeDifference(diff: ComparisonResult.Difference): String = when (diff) {
        is ComparisonResult.Difference.KindMismatch -> "kind mismatch: expected '${diff.expected}', got '${diff.actual}'"
        is ComparisonResult.Difference.TextMismatch -> "text mismatch: expected '${diff.expected}', got '${diff.actual}'"
        is ComparisonResult.Difference.IndexMismatch -> "index mismatch: expected ${diff.expected}, got ${diff.actual}"
        is ComparisonResult.Difference.ChildCountMismatch -> "child count mismatch: expected ${diff.expected}, got ${diff.actual}"
        is ComparisonResult.Difference.MissingNode -> "missing node: expected '${diff.expected}'"
        is ComparisonResult.Difference.ExtraNode -> "extra node: '${diff.actual}'"
        is ComparisonResult.Difference.NullNode -> "one node is null"
    }

    private fun compareRecursive(
        ours: Node?,
        swift: SwiftExpandParser.ParsedNode?,
        path: String,
        results: MutableList<ComparisonResult>
    ) {
        // Handle null cases
        if (ours == null && swift == null) {
            results.add(ComparisonResult.Match)
            return
        }
        if (ours == null) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.MissingNode(swift!!.kind)))
            return
        }
        if (swift == null) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.ExtraNode(ours.kind.name)))
            return
        }

        // Now both are non-null (Kotlin smart cast should work)
        compareNonNull(ours, swift, path, results)
    }

    private fun compareNonNull(
        ours: Node,
        swift: SwiftExpandParser.ParsedNode,
        path: String,
        results: MutableList<ComparisonResult>
    ) {
        // Compare kind (our NodeKind.name should match Swift's kind string)
        val ourKind = ours.kind.name
        val swiftKind = swift.kind
        if (ourKind != swiftKind) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.KindMismatch(swiftKind, ourKind)))
            // Continue comparing children even if kind differs
        }

        // Compare text payload
        val ourText = if (ours.hasText) ours.text else null
        val swiftText = swift.text
        if (ourText != swiftText) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.TextMismatch(swiftText, ourText)))
        }

        // Compare index payload
        val ourIndex = if (ours.hasIndex) ours.index else null
        val swiftIndex = swift.index
        if (ourIndex != swiftIndex) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.IndexMismatch(swiftIndex, ourIndex)))
        }

        // Compare children
        val ourChildCount = ours.numChildren
        val swiftChildCount = swift.children.size

        if (ourChildCount != swiftChildCount) {
            results.add(ComparisonResult.Mismatch(path, ComparisonResult.Difference.ChildCountMismatch(swiftChildCount, ourChildCount)))
        }

        // Compare each child
        val maxChildren = maxOf(ourChildCount, swiftChildCount)
        for (i in 0 until maxChildren) {
            val ourChild = if (i < ourChildCount) ours.getChild(i) else null
            val swiftChild = if (i < swiftChildCount) swift.children[i] else null
            val childPath = "$path[$i]"
            compareRecursive(ourChild, swiftChild, childPath, results)
        }
    }
}

/**
 * High-level comparison that combines parsing and comparison.
 */
object AstComparator {

    /**
     * Result of comparing a symbol's demangling.
     */
    data class SymbolComparisonResult(
        val symbol: String,
        val ourNode: Node?,
        val swiftNode: SwiftExpandParser.ParsedNode?,
        val differences: List<TreeComparator.ComparisonResult>,
        val parseError: String? = null
    ) {
        val matches: Boolean get() = differences.all { it is TreeComparator.ComparisonResult.Match }
        val bothParsed: Boolean get() = ourNode != null && swiftNode != null
        val oursParsed: Boolean get() = ourNode != null
        val swiftParsed: Boolean get() = swiftNode != null

        fun printReport() {
            println("=" .repeat(80))
            println("Symbol: $symbol")
            println("-".repeat(80))

            when {
                parseError != null -> {
                    println("ERROR: $parseError")
                }
                !swiftParsed && !oursParsed -> {
                    println("BOTH FAILED: Neither parser could handle this symbol")
                }
                !swiftParsed -> {
                    println("SWIFT FAILED (we succeeded)")
                    println("Our tree:")
                    println(ourNode?.expand())
                }
                !oursParsed -> {
                    println("WE FAILED (swift succeeded)")
                    println("Swift tree:")
                    println(swiftNode?.format())
                }
                matches -> {
                    println("MATCH - Trees are structurally identical")
                }
                else -> {
                    println("MISMATCH - ${differences.count { it is TreeComparator.ComparisonResult.Mismatch }} difference(s)")
                    println()
                    println(TreeComparator.summarize(differences))
                    println()
                    println("Swift tree:")
                    println(swiftNode?.format())
                    println()
                    println("Our tree:")
                    println(ourNode?.expand())
                }
            }
        }
    }

    private val demangler = Demangler()

    /**
     * Compares a symbol by demangling with both our parser and swift demangle.
     */
    fun compareSymbol(symbol: String): SymbolComparisonResult {
        val ourNode = try {
            demangler.demangleSymbol(symbol)
        } catch (e: Exception) {
            return SymbolComparisonResult(symbol, null, null, emptyList(), "Our parser threw: ${e.message}")
        }

        val swiftNode = try {
            SwiftExpandParser.parseSymbol(symbol)
        } catch (e: Exception) {
            return SymbolComparisonResult(symbol, ourNode, null, emptyList(), "Swift parser threw: ${e.message}")
        }

        val differences = TreeComparator.compare(ourNode, swiftNode)

        return SymbolComparisonResult(symbol, ourNode, swiftNode, differences)
    }

    /**
     * Compares multiple symbols and returns aggregate statistics.
     */
    fun compareSymbols(symbols: List<String>): ComparisonStats {
        val results = symbols.map { compareSymbol(it) }
        return ComparisonStats(results)
    }

    /**
     * Aggregate statistics for multiple symbol comparisons.
     */
    data class ComparisonStats(val results: List<SymbolComparisonResult>) {
        val total: Int get() = results.size
        val exactMatches: Int get() = results.count { it.matches && it.bothParsed }
        val mismatches: Int get() = results.count { !it.matches && it.bothParsed }
        val oursFailed: Int get() = results.count { !it.oursParsed && it.swiftParsed }
        val swiftFailed: Int get() = results.count { it.oursParsed && !it.swiftParsed }
        val bothFailed: Int get() = results.count { !it.oursParsed && !it.swiftParsed }
        val errors: Int get() = results.count { it.parseError != null }

        val matchRate: Double get() = if (total > 0) exactMatches.toDouble() / total else 0.0
        val parseRate: Double get() = if (total > 0) (exactMatches + mismatches).toDouble() / total else 0.0

        fun printSummary() {
            println("=" .repeat(80))
            println("COMPARISON SUMMARY")
            println("-".repeat(80))
            println("Total symbols:     $total")
            println("Exact matches:     $exactMatches (${String.format("%.1f", matchRate * 100)}%)")
            println("Mismatches:        $mismatches")
            println("We failed:         $oursFailed")
            println("Swift failed:      $swiftFailed")
            println("Both failed:       $bothFailed")
            if (errors > 0) println("Errors:            $errors")
            println("-".repeat(80))
            println("Parse rate:        ${String.format("%.1f", parseRate * 100)}%")
            println("Match rate:        ${String.format("%.1f", matchRate * 100)}%")
        }

        /**
         * Returns symbols that we parsed but don't match Swift's output.
         */
        fun getMismatches(): List<SymbolComparisonResult> = results.filter { !it.matches && it.bothParsed }

        /**
         * Returns symbols where we failed but Swift succeeded.
         */
        fun getOurFailures(): List<SymbolComparisonResult> = results.filter { !it.oursParsed && it.swiftParsed }
    }
}

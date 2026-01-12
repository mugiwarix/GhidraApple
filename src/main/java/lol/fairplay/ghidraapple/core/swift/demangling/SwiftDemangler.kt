package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * High-level Swift demangling API.
 *
 * This class provides a simple interface for demangling Swift symbols.
 * It combines the Demangler (for parsing) and NodePrinter (for output)
 * into a single, easy-to-use API.
 *
 * Example usage:
 * ```kotlin
 * val demangler = SwiftDemangler()
 *
 * // Simple demangling
 * val result = demangler.demangle("$s4test3fooyyF")
 * println(result) // "test.foo()"
 *
 * // Get the AST for further processing
 * val node = demangler.demangleToNode("$s4test3FooC")
 * ```
 */
class SwiftDemangler(
    private val options: DemangleOptions = DemangleOptions.default
) {
    private val demangler = Demangler()
    private val printer = NodePrinter(options)

    /**
     * Demangle a Swift symbol to its human-readable string form.
     *
     * @param mangledName The mangled Swift symbol (e.g., "$s4test3fooyyF")
     * @return The demangled string, or the original input if demangling fails
     */
    fun demangle(mangledName: String): String {
        val node = demangler.demangleSymbol(mangledName) ?: return mangledName
        val result = printer.print(node)
        return result.ifEmpty { mangledName }
    }

    /**
     * Demangle a Swift symbol to its AST representation.
     *
     * @param mangledName The mangled Swift symbol
     * @return The root AST node, or null if demangling fails
     */
    fun demangleToNode(mangledName: String): Node? {
        return demangler.demangleSymbol(mangledName)
    }

    /**
     * Demangle a type string (without the $s prefix).
     *
     * @param mangledType The mangled type string (e.g., "Si" for Int)
     * @return The demangled type string
     */
    fun demangleType(mangledType: String): String {
        val node = demangler.demangleType(mangledType) ?: return mangledType
        val result = printer.print(node)
        return result.ifEmpty { mangledType }
    }

    /**
     * Check if a string is a Swift mangled symbol.
     *
     * @param name The string to check
     * @return true if it looks like a Swift mangled name
     */
    fun isSwiftSymbol(name: String): Boolean {
        return ManglingUtils.isSwiftSymbol(name)
    }

    /**
     * Check if a string is a Swift 4+ mangled symbol that can be demangled.
     *
     * @param name The string to check
     * @return true if it's a demangleable Swift symbol
     */
    fun isMangledName(name: String): Boolean {
        return ManglingUtils.isMangledName(name)
    }

    /**
     * Clear internal state. Call between unrelated demanglings if needed.
     */
    fun clear() {
        demangler.clear()
    }

    companion object {
        /**
         * Default instance with standard options.
         */
        private val defaultInstance = SwiftDemangler()

        /**
         * Simplified instance for UI display.
         */
        private val simplifiedInstance = SwiftDemangler(DemangleOptions.simplifiedUI)

        /**
         * Quick demangle without creating an instance.
         *
         * @param mangledName The mangled Swift symbol
         * @return The demangled string
         */
        fun demangle(mangledName: String): String {
            return defaultInstance.demangle(mangledName)
        }

        /**
         * Quick demangle with simplified output for UI display.
         *
         * @param mangledName The mangled Swift symbol
         * @return The simplified demangled string
         */
        fun demangleSimplified(mangledName: String): String {
            return simplifiedInstance.demangle(mangledName)
        }

        /**
         * Check if a name is a Swift mangled symbol.
         */
        fun isSwiftSymbol(name: String): Boolean {
            return ManglingUtils.isSwiftSymbol(name)
        }
    }
}

package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * Punycode decoder for Swift mangled names.
 *
 * Swift uses a modified version of Punycode (RFC 3492) to encode non-ASCII
 * identifiers in mangled names. The Swift variant uses different delimiters
 * and is prefixed with "0" in the mangled name.
 *
 * See: https://www.rfc-editor.org/rfc/rfc3492
 */
object Punycode {

    // Punycode parameters
    private const val BASE = 36
    private const val TMIN = 1
    private const val TMAX = 26
    private const val SKEW = 38
    private const val DAMP = 700
    private const val INITIAL_BIAS = 72
    private const val INITIAL_N = 128

    // Swift-specific delimiter (different from standard Punycode)
    private const val DELIMITER = '_'

    /**
     * Decodes a Swift Punycode-encoded string.
     *
     * @param input The Punycode-encoded string (without the leading "0")
     * @return The decoded Unicode string, or null if decoding fails
     */
    fun decode(input: String): String? {
        if (input.isEmpty()) return ""

        // Find the last delimiter
        val delimiterIndex = input.lastIndexOf(DELIMITER)

        // Extract basic (ASCII) portion and encoded portion
        val basicPart = if (delimiterIndex >= 0) input.substring(0, delimiterIndex) else ""
        val encodedPart = if (delimiterIndex >= 0) input.substring(delimiterIndex + 1) else input

        // Start with the basic characters
        val output = StringBuilder(basicPart)

        var n = INITIAL_N
        var i = 0
        var bias = INITIAL_BIAS
        var pos = 0

        while (pos < encodedPart.length) {
            val oldI = i
            var w = 1
            var k = BASE

            while (true) {
                if (pos >= encodedPart.length) return null

                val digit = decodeDigit(encodedPart[pos++]) ?: return null
                if (digit >= BASE) return null

                // Check for overflow
                if (digit > (Int.MAX_VALUE - i) / w) return null
                i += digit * w

                val t = when {
                    k <= bias -> TMIN
                    k >= bias + TMAX -> TMAX
                    else -> k - bias
                }

                if (digit < t) break

                // Check for overflow
                if (w > Int.MAX_VALUE / (BASE - t)) return null
                w *= (BASE - t)
                k += BASE
            }

            val outputLength = output.length + 1
            bias = adaptBias(i - oldI, outputLength, oldI == 0)

            // Check for overflow
            if (i / outputLength > Int.MAX_VALUE - n) return null
            n += i / outputLength
            i %= outputLength

            // Insert the character
            if (n < 0 || n > 0x10FFFF) return null

            try {
                val chars = Character.toChars(n)
                output.insert(i, chars)
            } catch (e: IllegalArgumentException) {
                return null
            }

            i++
        }

        return output.toString()
    }

    /**
     * Decodes a Punycode digit character to its numeric value.
     *
     * Swift Punycode uses:
     * - 'a'-'z' -> 0-25
     * - '0'-'9' -> 26-35
     */
    private fun decodeDigit(c: Char): Int? {
        return when (c) {
            in 'a'..'z' -> c - 'a'
            in 'A'..'Z' -> c - 'A'  // Case-insensitive
            in '0'..'9' -> c - '0' + 26
            else -> null
        }
    }

    /**
     * Adapts the bias value according to the Punycode algorithm.
     */
    private fun adaptBias(delta: Int, numPoints: Int, firstTime: Boolean): Int {
        var d = if (firstTime) delta / DAMP else delta / 2
        d += d / numPoints

        var k = 0
        while (d > ((BASE - TMIN) * TMAX) / 2) {
            d /= (BASE - TMIN)
            k += BASE
        }

        return k + ((BASE - TMIN + 1) * d) / (d + SKEW)
    }

    /**
     * Decodes a Swift mangled identifier that may contain Punycode.
     *
     * In Swift mangling:
     * - Identifiers starting with "0" followed by Punycode-encoded content
     * - Example: "00teleio" decodes to "τελειο" (Greek)
     *
     * @param input The identifier as it appears in the mangled name
     * @return The decoded identifier, or null if decoding fails
     */
    fun decodeSwiftIdentifier(input: String): String? {
        // Check for Punycode prefix ("0" or "00" for substitutions)
        return when {
            input.startsWith("00") -> decode(input.substring(2))
            input.startsWith("0") && input.length > 1 -> decode(input.substring(1))
            else -> input  // Not Punycode-encoded, return as-is
        }
    }
}

package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * Utility functions for handling Swift mangling prefixes and related operations.
 */
object ManglingUtils {

    /**
     * Standard Swift module name.
     */
    const val STDLIB_NAME = "Swift"

    /**
     * Objective-C module name.
     */
    const val OBJC_MODULE_NAME = "__C"

    /**
     * C module name.
     */
    const val C_MODULE_NAME = "__C_Synthesized"

    /**
     * Maximum word substitution index (a-z = 26 letters).
     */
    const val MAX_NUM_WORDS = 26

    /**
     * Swift 4+ mangling prefix.
     */
    private const val MANGLING_PREFIX_STD = "\$s"

    /**
     * Swift 4+ mangling prefix (older variant).
     */
    private const val MANGLING_PREFIX_STD_OLD = "\$S"

    /**
     * Swift 4+ mangling prefix for stable ABI.
     */
    private const val MANGLING_PREFIX_STABLE = "_\$s"

    /**
     * Swift 4+ mangling prefix for stable ABI (older variant).
     */
    private const val MANGLING_PREFIX_STABLE_OLD = "_\$S"

    /**
     * Prefix for objc-related symbols.
     */
    private const val MANGLING_PREFIX_OBJC = "@objc"

    /**
     * Old Swift 3 mangling prefix.
     */
    private const val MANGLING_PREFIX_SWIFT3 = "_T0"

    /**
     * Very old Swift mangling prefix (before Swift 3).
     */
    private const val MANGLING_PREFIX_SWIFT_OLD = "_T"

    /**
     * Returns the length of the swift mangling prefix, or 0 if not a mangled Swift name.
     *
     * This does not include the old (<= Swift 3.x) mangling prefix "_T".
     */
    fun getManglingPrefixLength(mangledName: String): Int {
        if (mangledName.isEmpty()) return 0

        // Check for Swift 4+ prefixes
        return when {
            mangledName.startsWith(MANGLING_PREFIX_STABLE) -> MANGLING_PREFIX_STABLE.length
            mangledName.startsWith(MANGLING_PREFIX_STABLE_OLD) -> MANGLING_PREFIX_STABLE_OLD.length
            mangledName.startsWith(MANGLING_PREFIX_STD) -> MANGLING_PREFIX_STD.length
            mangledName.startsWith(MANGLING_PREFIX_STD_OLD) -> MANGLING_PREFIX_STD_OLD.length
            mangledName.startsWith(MANGLING_PREFIX_SWIFT3) -> MANGLING_PREFIX_SWIFT3.length
            else -> 0
        }
    }

    /**
     * Returns true if the name is a mangled Swift name (Swift 4+).
     *
     * This does not include the old (<= Swift 3.x) mangling prefix "_T".
     */
    fun isMangledName(mangledName: String): Boolean {
        return getManglingPrefixLength(mangledName) != 0
    }

    /**
     * Returns true if the name starts with any Swift mangling prefix.
     *
     * This includes the old (<= Swift 3.x) mangling prefix "_T".
     */
    fun isSwiftSymbol(mangledName: String): Boolean {
        if (mangledName.isEmpty()) return false

        // Check modern prefixes first
        if (getManglingPrefixLength(mangledName) != 0) return true

        // Check old Swift prefix
        return mangledName.startsWith(MANGLING_PREFIX_SWIFT_OLD)
    }

    /**
     * Returns true if the character is a digit (0-9).
     */
    fun Char.isDigit(): Boolean = this in '0'..'9'

    /**
     * Returns true if the character is a lowercase letter (a-z).
     */
    fun Char.isLowercase(): Boolean = this in 'a'..'z'

    /**
     * Returns true if the character is an uppercase letter (A-Z).
     */
    fun Char.isUppercase(): Boolean = this in 'A'..'Z'

    /**
     * Returns true if the character is a letter (a-z or A-Z).
     */
    fun Char.isLetter(): Boolean = isLowercase() || isUppercase()

    /**
     * Returns true if the character is alphanumeric.
     */
    fun Char.isAlphanumeric(): Boolean = isLetter() || isDigit()

    /**
     * Returns true if the character can start an identifier.
     */
    fun Char.isIdentifierStart(): Boolean = isLetter() || this == '_'

    /**
     * Returns true if the character can continue an identifier.
     */
    fun Char.isIdentifierContinue(): Boolean = isAlphanumeric() || this == '_'

    /**
     * Encodes a specialization pass as a character.
     */
    fun encodeSpecializationPass(pass: SpecializationPass): Char {
        return (pass.ordinal + '0'.code).toChar()
    }

    /**
     * Decodes a specialization pass from a character.
     */
    fun decodeSpecializationPass(c: Char): SpecializationPass? {
        val index = c - '0'
        return if (index >= 0 && index < SpecializationPass.entries.size) {
            SpecializationPass.entries[index]
        } else {
            null
        }
    }
}

/**
 * Directness of a reference.
 */
enum class Directness {
    Direct,
    Indirect
}

/**
 * The pass that caused a specialization to occur.
 */
enum class SpecializationPass {
    AllocBoxToStack,
    ClosureSpecializer,
    CapturePromotion,
    CapturePropagation,
    FunctionSignatureOpts,
    GenericSpecializer,
    MoveDiagnosticInOutToOut,
    AsyncDemotion,
    PackSpecialization,
    EmbeddedWitnessCallSpecialization
}

/**
 * Function signature specialization parameter kinds.
 */
enum class FunctionSigSpecializationParamKind(val value: Int) {
    // Option flags (bits 0-5)
    ConstantPropFunction(0),
    ConstantPropGlobal(1),
    ConstantPropInteger(2),
    ConstantPropFloat(3),
    ConstantPropString(4),
    ClosureProp(5),
    BoxToValue(6),
    BoxToStack(7),
    InOutToOut(8),
    ConstantPropKeyPath(9),
    ConstantPropStruct(10),
    ClosurePropPreviousArg(11);

    companion object {
        // Option set flags (bits 6+)
        const val Dead = 1 shl 6
        const val OwnedToGuaranteed = 1 shl 7
        const val SROA = 1 shl 8
        const val GuaranteedToOwned = 1 shl 9
        const val ExistentialToGeneric = 1 shl 10

        fun fromValue(value: Int): FunctionSigSpecializationParamKind? {
            val baseKind = value and 0x3F  // Mask off the option flags
            return entries.find { it.value == baseKind }
        }
    }
}

/**
 * AutoDiff function kinds.
 */
enum class AutoDiffFunctionKind(val char: Char) {
    JVP('f'),
    VJP('r'),
    Differential('d'),
    Pullback('p');

    companion object {
        fun fromChar(c: Char): AutoDiffFunctionKind? = entries.find { it.char == c }
    }
}

/**
 * Mangled differentiability kinds.
 */
enum class MangledDifferentiabilityKind(val char: Char) {
    NonDifferentiable('\u0000'),
    Forward('f'),
    Reverse('r'),
    Normal('d'),
    Linear('l');

    companion object {
        fun fromChar(c: Char): MangledDifferentiabilityKind? = entries.find { it.char == c }
    }
}

/**
 * Value witness kinds with their 2-character mangling codes.
 */
enum class ValueWitnessKind(val mangling: String) {
    AllocateBuffer("al"),
    AssignWithCopy("ca"),
    AssignWithTake("ta"),
    DeallocateBuffer("de"),
    Destroy("xx"),
    DestroyBuffer("XX"),
    DestroyArray("Xx"),
    InitializeBufferWithCopyOfBuffer("CP"),
    InitializeBufferWithCopy("Cp"),
    InitializeWithCopy("cp"),
    InitializeBufferWithTake("Tk"),
    InitializeWithTake("tk"),
    ProjectBuffer("pr"),
    InitializeBufferWithTakeOfBuffer("TK"),
    InitializeArrayWithCopy("Cc"),
    InitializeArrayWithTakeFrontToBack("Tt"),
    InitializeArrayWithTakeBackToFront("tT"),
    StoreExtraInhabitant("xs"),
    GetExtraInhabitantIndex("xg"),
    GetEnumTag("ug"),
    DestructiveProjectEnumData("up"),
    DestructiveInjectEnumTag("ui"),
    GetEnumTagSinglePayload("et"),
    StoreEnumTagSinglePayload("st");

    companion object {
        private val byMangling = entries.associateBy { it.mangling }

        fun fromMangling(mangling: String): ValueWitnessKind? = byMangling[mangling]
    }
}

/**
 * Symbolic reference kinds.
 */
enum class SymbolicReferenceKind(val code: Int) {
    Context(0x01),
    ContextDescriptor(0x02),
    AccessorFunctionReference(0x09),
    UniqueExtendedExistentialTypeShape(0x0A),
    NonUniqueExtendedExistentialTypeShape(0x0B),
    ObjectiveCProtocol(0x0C);

    companion object {
        private val byCode = entries.associateBy { it.code }

        fun fromCode(code: Int): SymbolicReferenceKind? = byCode[code]
    }
}

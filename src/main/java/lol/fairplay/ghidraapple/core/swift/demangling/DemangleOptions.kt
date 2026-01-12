package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * Display style options for the Swift demangler.
 *
 * These options control how the demangled output is formatted when
 * converting the AST back to a human-readable string.
 */
data class DemangleOptions(
    /**
     * Synthesize sugar types like Optional<T> as T?, Array<T> as [T], etc.
     */
    val synthesizeSugarOnTypes: Boolean = false,

    /**
     * Qualify entities with their full context path.
     */
    val qualifyEntities: Boolean = true,

    /**
     * Display extension contexts.
     */
    val displayExtensionContexts: Boolean = true,

    /**
     * Display the unmangled suffix if present.
     */
    val displayUnmangledSuffix: Boolean = true,

    /**
     * Display module names in output.
     */
    val displayModuleNames: Boolean = true,

    /**
     * Display generic specializations.
     */
    val displayGenericSpecializations: Boolean = true,

    /**
     * Display protocol conformances.
     */
    val displayProtocolConformances: Boolean = true,

    /**
     * Display where clauses.
     */
    val displayWhereClauses: Boolean = true,

    /**
     * Display entity types.
     */
    val displayEntityTypes: Boolean = true,

    /**
     * Display local name contexts.
     */
    val displayLocalNameContexts: Boolean = true,

    /**
     * Shorten partial apply thunks.
     */
    val shortenPartialApply: Boolean = false,

    /**
     * Shorten thunk names.
     */
    val shortenThunk: Boolean = false,

    /**
     * Shorten value witness names.
     */
    val shortenValueWitness: Boolean = false,

    /**
     * Shorten archetype names.
     */
    val shortenArchetype: Boolean = false,

    /**
     * Show private discriminators.
     */
    val showPrivateDiscriminators: Boolean = true,

    /**
     * Show function argument types.
     */
    val showFunctionArgumentTypes: Boolean = true,

    /**
     * Display debugger-generated module names.
     */
    val displayDebuggerGeneratedModule: Boolean = true,

    /**
     * Display the Swift standard library module name.
     */
    val displayStdlibModule: Boolean = true,

    /**
     * Display the Objective-C module name.
     */
    val displayObjCModule: Boolean = true,

    /**
     * Print for type name only (no entity context).
     */
    val printForTypeName: Boolean = false,

    /**
     * Show async resume partial functions.
     */
    val showAsyncResumePartial: Boolean = true,

    /**
     * Show closure signatures.
     */
    val showClosureSignature: Boolean = true,

    /**
     * If nonempty, entities in this module will not be qualified.
     */
    val hidingCurrentModule: String = "",

    /**
     * Function to generate generic parameter names.
     * Default generates: A, B, C, ... A1, B1, C1, ...
     */
    val genericParameterName: (depth: Long, index: Long) -> String = ::defaultGenericParameterName
) {
    companion object {
        /**
         * Default options suitable for most use cases.
         */
        val default = DemangleOptions()

        /**
         * Simplified options for UI display - shorter output.
         */
        val simplifiedUI = DemangleOptions(
            synthesizeSugarOnTypes = true,
            qualifyEntities = true,
            displayExtensionContexts = false,
            displayUnmangledSuffix = false,
            displayModuleNames = false,
            displayGenericSpecializations = false,
            displayProtocolConformances = false,
            displayWhereClauses = false,
            displayEntityTypes = false,
            shortenPartialApply = true,
            shortenThunk = true,
            shortenValueWitness = true,
            shortenArchetype = true,
            showPrivateDiscriminators = false,
            showFunctionArgumentTypes = false,
            showAsyncResumePartial = false
        )

        /**
         * Default generic parameter name generator.
         *
         * Generates names like: A, B, C, ... Z, A1, B1, C1, ...
         */
        fun defaultGenericParameterName(depth: Long, index: Long): String {
            // Use Greek letters for dependent types (τ_depth_index)
            if (depth > 0 || index >= 26) {
                return "τ_${depth}_$index"
            }
            return ('A'.code + index.toInt()).toChar().toString()
        }
    }
}

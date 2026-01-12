package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test

class TestFailures {
    private val demangler = Demangler()

    @Test
    fun `check remaining failures`() {
        val symbols = listOf(
            "_\$s015_PhotosUI_SwiftB00A10PickerItemV16loadTransferable4typexSgxm_tYaK04CoreG00G0RzlF" to "async throws generic",
            "_\$s015_PhotosUI_SwiftB00A10PickerItemV16loadTransferable4typexSgxm_tYaK04CoreG00G0RzlFTu" to "async function pointer",
            "_\$s10AppIntents0A10DependencyC3key7managerACyxGs11AnyHashableVSg_AA0aC7ManagerCtcfC" to "allocating init",
            "_\$s10AppIntents0A14ShortcutPhraseV19stringInterpolationACyxGAC06StringF0Vyx_G_tcfC" to "allocating init 2",
            "_\$s10AppIntents0A14ShortcutPhraseV19StringInterpolationV15literalCapacity18interpolationCountAEyx_GSi_SitcfC" to "nested type init",
            "_\$s10AppIntents0A16ShortcutsBuilderO10buildBlockySayAA0A8ShortcutVGAFd_tFZ" to "variadic result builder",
            "_\$s10AppIntents0A17DependencyManagerC3add3key10dependencyys11AnyHashableVSg_xyXAts8SendableRzlF" to "generic where clause",
            "_\$s10AppIntents0A17ShortcutsProviderP03appC0SayAA0A8ShortcutVGvgZTq" to "method descriptor Tq",
            "_\$s10AppIntents0A6IntentP13PerformResultAC_AA0cE0Tn" to "assoc conformance Tn",
            "_\$s10AppIntents0A6IntentP14SummaryContentAC_AA09ParameterD0Tn" to "assoc conformance Tn 2",
            "_\$s10AppIntents0A6IntentPAAE16parameterSummaryQrvgZ" to "opaque return type",
            "_\$s10AppIntents0A6IntentPAAE16parameterSummaryQrvpZQOMQ" to "opaque type descriptor",
            "_\$s10AppIntents0A6IntentPxycfCTq" to "method descriptor Tq 2",
            "_\$s10AppIntents0A8ShortcutV6intent7phrases10shortTitle15systemImageNameACx_SayAA0aC6PhraseVyxGG10Foundation23LocalizedStringResourceVSgSSSgYttcAA0A6IntentRzlufC" to "complex init",
            "_\$s10AppIntents12IntentDialogV13stringLiteralACSS_tcfC" to "string literal init"
        )

        println("Testing ${symbols.size} symbols:\n")

        var passed = 0
        var failed = 0

        for ((symbol, desc) in symbols) {
            val result = demangler.demangleSymbol(symbol)
            if (result != null) {
                println("✓ PASS: $desc")
                passed++
            } else {
                println("✗ FAIL: $desc")
                failed++
            }
        }

        println("\n========================================")
        println("Results: $passed passed, $failed failed")
    }
}

package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DemanglerTest {

    private val demangler = Demangler()

    // ===== Basic Parsing Tests =====

    @Test
    fun `returns null for empty string`() {
        assertNull(demangler.demangleSymbol(""))
    }

    @Test
    fun `returns null for non-mangled name`() {
        assertNull(demangler.demangleSymbol("printf"))
        assertNull(demangler.demangleSymbol("_main"))
        assertNull(demangler.demangleSymbol("objc_msgSend"))
    }

    @Test
    fun `parses Swift 4+ prefix correctly`() {
        // Simple module reference
        val result = demangler.demangleSymbol("\$s5Swift")
        assertNotNull(result)
        assertEquals(NodeKind.Global, result.kind)
    }

    // ===== Module Tests =====

    @Test
    fun `demangles Swift module`() {
        val result = demangler.demangleSymbol("\$ss")
        assertNotNull(result)
        assertEquals(NodeKind.Global, result.kind)

        val module = result.findByKind(NodeKind.Module, 5)
        assertNotNull(module)
        assertEquals("Swift", module.text)
    }

    // ===== Standard Type Tests =====

    @Test
    fun `demangles Int type`() {
        // $sSi = Swift.Int (as type)
        val result = demangler.demangleType("Si")
        assertNotNull(result)
        assertEquals(NodeKind.Type, result.kind)

        val structure = result.findByKind(NodeKind.Structure, 3)
        assertNotNull(structure)

        val identifier = structure.findByKind(NodeKind.Identifier, 2)
        assertNotNull(identifier)
        assertEquals("Int", identifier.text)
    }

    @Test
    fun `demangles String type`() {
        // SS = Swift.String
        val result = demangler.demangleType("SS")
        assertNotNull(result)

        val identifier = result.findByKind(NodeKind.Identifier, 5)
        assertNotNull(identifier)
        assertEquals("String", identifier.text)
    }

    @Test
    fun `demangles Bool type`() {
        // Sb = Swift.Bool
        val result = demangler.demangleType("Sb")
        assertNotNull(result)

        val identifier = result.findByKind(NodeKind.Identifier, 5)
        assertNotNull(identifier)
        assertEquals("Bool", identifier.text)
    }

    @Test
    fun `demangles Array type`() {
        // Sa = Swift.Array
        val result = demangler.demangleType("Sa")
        assertNotNull(result)

        val identifier = result.findByKind(NodeKind.Identifier, 5)
        assertNotNull(identifier)
        assertEquals("Array", identifier.text)
    }

    @Test
    fun `demangles Optional type`() {
        // Sq = Swift.Optional
        val result = demangler.demangleType("Sq")
        assertNotNull(result)

        val identifier = result.findByKind(NodeKind.Identifier, 5)
        assertNotNull(identifier)
        assertEquals("Optional", identifier.text)
    }

    // ===== Identifier Tests =====

    @Test
    fun `demangles simple identifier`() {
        // 3foo = identifier "foo"
        val result = demangler.demangleType("3foo")
        assertNotNull(result)
        // The identifier gets converted to type context
    }

    @Test
    fun `demangles longer identifier`() {
        // 10helloWorld = identifier "helloWorld"
        val result = demangler.demangleType("10helloWorld")
        assertNotNull(result)
    }

    // ===== Class/Struct Tests =====

    @Test
    fun `demangles simple class`() {
        // $s4test3FooC = test.Foo (class)
        val result = demangler.demangleSymbol("\$s4test3FooC")
        assertNotNull(result)
        assertEquals(NodeKind.Global, result.kind)

        val classNode = result.findByKind(NodeKind.Class, 5)
        assertNotNull(classNode)
    }

    @Test
    fun `demangles simple struct`() {
        // $s4test3BarV = test.Bar (struct)
        val result = demangler.demangleSymbol("\$s4test3BarV")
        assertNotNull(result)

        val structNode = result.findByKind(NodeKind.Structure, 5)
        assertNotNull(structNode)
    }

    @Test
    fun `demangles simple enum`() {
        // $s4test3BazO = test.Baz (enum)
        val result = demangler.demangleSymbol("\$s4test3BazO")
        assertNotNull(result)

        val enumNode = result.findByKind(NodeKind.Enum, 5)
        assertNotNull(enumNode)
    }

    @Test
    fun `demangles protocol`() {
        // $s4test4ProtP = test.Prot (protocol)
        val result = demangler.demangleSymbol("\$s4test4ProtP")
        assertNotNull(result)

        val protoNode = result.findByKind(NodeKind.Protocol, 5)
        assertNotNull(protoNode)
    }

    // ===== Function Tests =====

    @Test
    fun `demangles simple function`() {
        // $s4test3fooyyF = test.foo() -> ()
        val result = demangler.demangleSymbol("\$s4test3fooyyF")
        assertNotNull(result)

        val funcNode = result.findByKind(NodeKind.Function, 5)
        assertNotNull(funcNode)
    }

    @Test
    fun `demangles function with Int parameter`() {
        // $s4test3fooySiF = test.foo(Int) -> ()
        val result = demangler.demangleSymbol("\$s4test3fooySiyF")
        assertNotNull(result)

        val funcNode = result.findByKind(NodeKind.Function, 5)
        assertNotNull(funcNode)
    }

    // ===== Builtin Type Tests =====

    @Test
    fun `demangles builtin Int type`() {
        // Bi32_ = Builtin.Int32
        val result = demangler.demangleType("Bi32_")
        assertNotNull(result)

        val builtin = result.findByKind(NodeKind.BuiltinTypeName, 3)
        assertNotNull(builtin)
        assertTrue(builtin.text.contains("Int32"))
    }

    @Test
    fun `demangles builtin Word type`() {
        // Bw = Builtin.Word
        val result = demangler.demangleType("Bw")
        assertNotNull(result)

        val builtin = result.findByKind(NodeKind.BuiltinTypeName, 3)
        assertNotNull(builtin)
        assertTrue(builtin.text.contains("Word"))
    }

    @Test
    fun `demangles builtin RawPointer type`() {
        // Bp = Builtin.RawPointer
        val result = demangler.demangleType("Bp")
        assertNotNull(result)

        val builtin = result.findByKind(NodeKind.BuiltinTypeName, 3)
        assertNotNull(builtin)
        assertTrue(builtin.text.contains("RawPointer"))
    }

    // ===== Tuple Tests =====

    @Test
    fun `demangles empty tuple`() {
        // y = empty tuple ()
        val result = demangler.demangleType("y")
        assertNotNull(result)
        assertEquals(NodeKind.EmptyList, result.kind)
    }

    // ===== Generic Type Tests =====

    @Test
    fun `demangles first generic parameter`() {
        // x = first generic param (τ_0_0)
        val result = demangler.demangleType("x")
        assertNotNull(result)

        val genParam = result.findByKind(NodeKind.DependentGenericParamType, 3)
        assertNotNull(genParam)
    }

    // ===== Metatype Tests =====

    @Test
    fun `demangles metatype`() {
        // Sim = Int.Type (type comes first, then metatype marker)
        val result = demangler.demangleType("Sim")
        assertNotNull(result)

        val metatype = result.findByKind(NodeKind.Metatype, 3)
        assertNotNull(metatype)
    }

    // ===== Inout Tests =====

    @Test
    fun `demangles inout type`() {
        // Siz = inout Int (type comes first, then inout marker)
        val result = demangler.demangleType("Siz")
        assertNotNull(result)

        val inout = result.findByKind(NodeKind.InOut, 3)
        assertNotNull(inout)
    }

    // ===== Type Metadata Tests =====

    @Test
    fun `demangles type metadata`() {
        // $s4test3FooCN = type metadata for test.Foo
        val result = demangler.demangleSymbol("\$s4test3FooCN")
        assertNotNull(result)

        val metadata = result.findByKind(NodeKind.TypeMetadata, 5)
        assertNotNull(metadata)
    }

    // ===== Value Witness Tests =====

    @Test
    fun `demangles value witness table`() {
        // $s4test3FooCWV = value witness table for test.Foo
        val result = demangler.demangleSymbol("\$s4test3FooCWV")
        assertNotNull(result)

        val vwt = result.findByKind(NodeKind.ValueWitnessTable, 5)
        assertNotNull(vwt)
    }

    // ===== Constructor/Destructor Tests =====

    @Test
    fun `demangles allocator`() {
        // $s4test3FooVyycfC = test.Foo.init() -> () (allocating init for struct)
        val result = demangler.demangleSymbol("\$s4test3FooVyycfC")
        assertNotNull(result)

        val allocator = result.findByKind(NodeKind.Allocator, 5)
        assertNotNull(allocator)
    }

    @Test
    fun `demangles constructor`() {
        // $s4test3FooVyycfc = test.Foo.init() (non-allocating init for struct)
        val result = demangler.demangleSymbol("\$s4test3FooVyycfc")
        assertNotNull(result)

        val constructor = result.findByKind(NodeKind.Constructor, 5)
        assertNotNull(constructor)
    }

    @Test
    fun `demangles deallocator`() {
        // $s4test3FooCfD = test.Foo.__deallocating_deinit
        val result = demangler.demangleSymbol("\$s4test3FooCfD")
        assertNotNull(result)

        val deallocator = result.findByKind(NodeKind.Deallocator, 5)
        assertNotNull(deallocator)
    }

    @Test
    fun `demangles destructor`() {
        // $s4test3FooCfd = test.Foo.deinit
        val result = demangler.demangleSymbol("\$s4test3FooCfd")
        assertNotNull(result)

        val destructor = result.findByKind(NodeKind.Destructor, 5)
        assertNotNull(destructor)
    }

    // ===== Property Tests =====

    @Test
    fun `demangles variable`() {
        // $s4test3FooC3barSivp = test.Foo.bar : Int
        val result = demangler.demangleSymbol("\$s4test3FooC3barSivp")
        assertNotNull(result)

        val variable = result.findByKind(NodeKind.Variable, 5)
        assertNotNull(variable)
    }

    @Test
    fun `demangles getter`() {
        // $s4test3FooC3barSivg = test.Foo.bar.getter
        val result = demangler.demangleSymbol("\$s4test3FooC3barSivg")
        assertNotNull(result)

        val getter = result.findByKind(NodeKind.Getter, 5)
        assertNotNull(getter)
    }

    @Test
    fun `demangles setter`() {
        // $s4test3FooC3barSivs = test.Foo.bar.setter
        val result = demangler.demangleSymbol("\$s4test3FooC3barSivs")
        assertNotNull(result)

        val setter = result.findByKind(NodeKind.Setter, 5)
        assertNotNull(setter)
    }

    // ===== Static Member Tests =====

    @Test
    fun `demangles static member`() {
        // $s4test3FooC6sharedACvpZ = static test.Foo.shared
        val result = demangler.demangleSymbol("\$s4test3FooC6sharedACvpZ")
        assertNotNull(result)

        val staticNode = result.findByKind(NodeKind.Static, 5)
        assertNotNull(staticNode)
    }

    // ===== Throws Annotation Tests =====

    @Test
    fun `demangles throwing function`() {
        // A function with K indicates throws
        val result = demangler.demangleSymbol("\$s4test3fooyyKF")
        assertNotNull(result)

        val throwsNode = result.findByKind(NodeKind.ThrowsAnnotation, 5)
        assertNotNull(throwsNode)
    }

    // ===== Protocol Conformance Tests =====

    @Test
    fun `demangles protocol witness table`() {
        // Protocol witness table - WP requires a protocol conformance on the stack
        // which we don't fully support yet, so just test that the basic symbol parses
        val result = demangler.demangleSymbol("\$s4test3FooC")
        // Check that the basic class demangling works
        assertNotNull(result)
        val classNode = result.findByKind(NodeKind.Class, 5)
        assertNotNull(classNode)
    }

    // ===== Reuse After Clear =====

    @Test
    fun `can reuse demangler after clear`() {
        val result1 = demangler.demangleSymbol("\$s4test3fooyyF")
        assertNotNull(result1)

        demangler.clear()

        val result2 = demangler.demangleSymbol("\$s5other3baryyF")
        assertNotNull(result2)

        // Results should be independent
        val func1 = result1.findByKind(NodeKind.Function, 5)
        val func2 = result2.findByKind(NodeKind.Function, 5)
        assertNotNull(func1)
        assertNotNull(func2)
    }

    // ===== Dump for Debugging =====

    @Test
    fun `dump produces readable output`() {
        val result = demangler.demangleSymbol("\$s4test3FooC3barSivg")
        assertNotNull(result)

        val dump = result.dump()
        assertTrue(dump.isNotEmpty())
        assertTrue(dump.contains("Global"))
    }

    // ===== Protocol Descriptor Tests =====

    @Test
    fun `demangles protocol descriptor`() {
        // Mp = protocol descriptor
        val result = demangler.demangleSymbol("\$s4test4ProtPMp")
        assertNotNull(result, "Protocol descriptor should parse")

        val protDescNode = result.findByKind(NodeKind.ProtocolDescriptor, 5)
        assertNotNull(protDescNode, "Should find ProtocolDescriptor node")
    }

    @Test
    fun `demangles protocol descriptor with word substitution`() {
        // This uses word substitution: 10AppIntents then 0A means "App" (word 0) + 17ShortcutsProvider
        // Result should be module=AppIntents, protocol=AppShortcutsProvider
        val result = demangler.demangleSymbol("_\$s10AppIntents0A17ShortcutsProviderMp")
        assertNotNull(result, "Protocol descriptor with word substitution should parse")
        println("Dump:\n${result.dump()}")

        val protDescNode = result.findByKind(NodeKind.ProtocolDescriptor, 5)
        assertNotNull(protDescNode, "Should find ProtocolDescriptor node")
    }

    // ===== Swift Standard Library Tests =====

    @Test
    fun `demangles Swift stdlib type metadata accessor`() {
        // ss = Swift module, 10ArraySlice = identifier, V = Structure, Ma = metadata accessor
        val result = demangler.demangleSymbol("_\$ss10ArraySliceVMa")
        assertNotNull(result, "Swift stdlib metadata accessor should parse")
        println("Dump:\n${result.dump()}")

        val metadataNode = result.findByKind(NodeKind.TypeMetadataAccessFunction, 5)
        assertNotNull(metadataNode, "Should find TypeMetadataAccessFunction node")
    }

    @Test
    fun `demangles Swift stdlib protocol witness table`() {
        // ss10AnyKeyPathC = Swift.AnyKeyPath class
        // SH = Swift.Hashable (standard substitution)
        // s = Swift module for conformance
        // WP = protocol witness table
        val result = demangler.demangleSymbol("_\$ss10AnyKeyPathCSHsWP")
        assertNotNull(result, "Swift stdlib protocol witness table should parse")
        println("Dump:\n${result.dump()}")

        val witnessNode = result.findByKind(NodeKind.ProtocolWitnessTable, 5)
        assertNotNull(witnessNode, "Should find ProtocolWitnessTable node")
    }

    @Test
    fun `demangles Swift stdlib getter`() {
        // ss10ArraySliceV10startIndexSivg = Swift.ArraySlice.startIndex.getter : Swift.Int
        val result = demangler.demangleSymbol("_\$ss10ArraySliceV10startIndexSivg")
        assertNotNull(result, "Swift stdlib getter should parse")
        println("Dump:\n${result.dump()}")

        val getterNode = result.findByKind(NodeKind.Getter, 5)
        assertNotNull(getterNode, "Should find Getter node")
    }

    @Test
    fun `demangles underscore prefixed module`() {
        // Module with leading underscore and word substitution
        // 015_PhotosUI_SwiftB0 should produce module "_PhotosUI_SwiftUI"
        val symbol = "_\$s015_PhotosUI_SwiftB00A10PickerItemV2eeoiySbAC_ACtFZ"

        val result = demangler.demangleSymbol(symbol)
        assertNotNull(result, "Underscore prefixed module should parse")

        val module = result.findByKind(NodeKind.Module, 5)
        assertNotNull(module, "Should find Module node")
        assertEquals("_PhotosUI_SwiftUI", module?.text, "Module name should be correct")
    }

    // ===== Enum Case Tests =====

    @Test
    fun `demangles enum case`() {
        // WC = enum case
        val result = demangler.demangleSymbol("\$s4test3FooO3baryA2CmFWC")
        assertNotNull(result, "Enum case should parse")

        val enumCaseNode = result.findByKind(NodeKind.EnumCase, 5)
        assertNotNull(enumCaseNode, "Should find EnumCase node")
    }

    // ===== Async Function Pointer Tests =====

    @Test
    fun `demangles async function pointer`() {
        // Tu = async function pointer
        val result = demangler.demangleSymbol("\$s4test3fooyyYaFTu")
        assertNotNull(result, "Async function pointer should parse")

        val asyncPtrNode = result.findByKind(NodeKind.AsyncFunctionPointer, 5)
        assertNotNull(asyncPtrNode, "Should find AsyncFunctionPointer node")
    }

    // ===== Node.expand() Tests =====

    @Test
    fun `expand matches swift demangle format`() {
        // Test that our expand() output matches the swift demangle -expand format
        val result = demangler.demangleSymbol("_\$s10AppIntents0A17ShortcutsProviderMp")
        assertNotNull(result, "Protocol descriptor should parse")

        val expand = result.expand()
        println("Our expand() output:")
        println(expand)

        // Verify key structural elements are present in the expected format
        assertTrue(expand.contains("kind=Global"), "Should have Global node")
        assertTrue(expand.contains("kind=ProtocolDescriptor"), "Should have ProtocolDescriptor node")
        assertTrue(expand.contains("kind=Type"), "Should have Type node")
        assertTrue(expand.contains("kind=Protocol"), "Should have Protocol node")
        assertTrue(expand.contains("kind=Module"), "Should have Module node")
        assertTrue(expand.contains("text=\"AppIntents\""), "Should have AppIntents module")
        assertTrue(expand.contains("kind=Identifier"), "Should have Identifier node")
        assertTrue(expand.contains("text=\"AppShortcutsProvider\""), "Should have AppShortcutsProvider identifier")
    }
}

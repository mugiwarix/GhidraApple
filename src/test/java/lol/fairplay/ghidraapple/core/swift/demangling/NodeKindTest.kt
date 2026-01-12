package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NodeKindTest {

    @Test
    fun `isContext returns true for context nodes`() {
        assertTrue(NodeKind.isContext(NodeKind.Class))
        assertTrue(NodeKind.isContext(NodeKind.Structure))
        assertTrue(NodeKind.isContext(NodeKind.Enum))
        assertTrue(NodeKind.isContext(NodeKind.Protocol))
        assertTrue(NodeKind.isContext(NodeKind.Function))
        assertTrue(NodeKind.isContext(NodeKind.Module))
        assertTrue(NodeKind.isContext(NodeKind.Extension))
        assertTrue(NodeKind.isContext(NodeKind.Constructor))
        assertTrue(NodeKind.isContext(NodeKind.Destructor))
        assertTrue(NodeKind.isContext(NodeKind.Getter))
        assertTrue(NodeKind.isContext(NodeKind.Setter))
        assertTrue(NodeKind.isContext(NodeKind.Variable))
        assertTrue(NodeKind.isContext(NodeKind.Subscript))
    }

    @Test
    fun `isContext returns false for non-context nodes`() {
        assertFalse(NodeKind.isContext(NodeKind.Type))
        assertFalse(NodeKind.isContext(NodeKind.Identifier))
        assertFalse(NodeKind.isContext(NodeKind.FunctionType))
        assertFalse(NodeKind.isContext(NodeKind.Global))
        assertFalse(NodeKind.isContext(NodeKind.ReturnType))
        assertFalse(NodeKind.isContext(NodeKind.ArgumentTuple))
    }

    @Test
    fun `isNominalType identifies nominal types`() {
        assertTrue(NodeKind.isNominalType(NodeKind.Class))
        assertTrue(NodeKind.isNominalType(NodeKind.Structure))
        assertTrue(NodeKind.isNominalType(NodeKind.Enum))
        assertTrue(NodeKind.isNominalType(NodeKind.Protocol))
        assertTrue(NodeKind.isNominalType(NodeKind.OtherNominalType))

        assertFalse(NodeKind.isNominalType(NodeKind.TypeAlias))
        assertFalse(NodeKind.isNominalType(NodeKind.BoundGenericClass))
        assertFalse(NodeKind.isNominalType(NodeKind.Function))
    }

    @Test
    fun `isBoundGenericType identifies bound generic types`() {
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericClass))
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericStructure))
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericEnum))
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericProtocol))
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericTypeAlias))
        assertTrue(NodeKind.isBoundGenericType(NodeKind.BoundGenericFunction))

        assertFalse(NodeKind.isBoundGenericType(NodeKind.Class))
        assertFalse(NodeKind.isBoundGenericType(NodeKind.GenericSpecialization))
    }

    @Test
    fun `isTypeNode identifies type nodes`() {
        assertTrue(NodeKind.isTypeNode(NodeKind.Type))
        assertTrue(NodeKind.isTypeNode(NodeKind.FunctionType))
        assertTrue(NodeKind.isTypeNode(NodeKind.ThinFunctionType))
        assertTrue(NodeKind.isTypeNode(NodeKind.NoEscapeFunctionType))
        assertTrue(NodeKind.isTypeNode(NodeKind.Tuple))
        assertTrue(NodeKind.isTypeNode(NodeKind.Metatype))
        assertTrue(NodeKind.isTypeNode(NodeKind.InOut))
        assertTrue(NodeKind.isTypeNode(NodeKind.Weak))
        assertTrue(NodeKind.isTypeNode(NodeKind.Unowned))

        // Nominal types are also type nodes
        assertTrue(NodeKind.isTypeNode(NodeKind.Class))
        assertTrue(NodeKind.isTypeNode(NodeKind.Structure))

        // Bound generics are type nodes
        assertTrue(NodeKind.isTypeNode(NodeKind.BoundGenericClass))

        assertFalse(NodeKind.isTypeNode(NodeKind.Global))
        assertFalse(NodeKind.isTypeNode(NodeKind.Identifier))
        assertFalse(NodeKind.isTypeNode(NodeKind.Function))
    }

    @Test
    fun `isFunctionAttribute identifies function attributes`() {
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.ThrowsAnnotation))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.TypedThrowsAnnotation))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.AsyncAnnotation))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.ConcurrentFunctionType))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.GlobalActorFunctionType))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.DifferentiableFunctionType))
        assertTrue(NodeKind.isFunctionAttribute(NodeKind.NoDerivative))

        assertFalse(NodeKind.isFunctionAttribute(NodeKind.FunctionType))
        assertFalse(NodeKind.isFunctionAttribute(NodeKind.Function))
    }

    @Test
    fun `isSpecialization identifies specialization nodes`() {
        assertTrue(NodeKind.isSpecialization(NodeKind.GenericSpecialization))
        assertTrue(NodeKind.isSpecialization(NodeKind.GenericSpecializationNotReAbstracted))
        assertTrue(NodeKind.isSpecialization(NodeKind.GenericPartialSpecialization))
        assertTrue(NodeKind.isSpecialization(NodeKind.FunctionSignatureSpecialization))
        assertTrue(NodeKind.isSpecialization(NodeKind.InlinedGenericFunction))

        assertFalse(NodeKind.isSpecialization(NodeKind.GenericSpecializationParam))
        assertFalse(NodeKind.isSpecialization(NodeKind.Function))
    }

    @Test
    fun `isAccessor identifies accessor nodes`() {
        assertTrue(NodeKind.isAccessor(NodeKind.Getter))
        assertTrue(NodeKind.isAccessor(NodeKind.Setter))
        assertTrue(NodeKind.isAccessor(NodeKind.WillSet))
        assertTrue(NodeKind.isAccessor(NodeKind.DidSet))
        assertTrue(NodeKind.isAccessor(NodeKind.ReadAccessor))
        assertTrue(NodeKind.isAccessor(NodeKind.ModifyAccessor))
        assertTrue(NodeKind.isAccessor(NodeKind.InitAccessor))
        assertTrue(NodeKind.isAccessor(NodeKind.GlobalGetter))
        assertTrue(NodeKind.isAccessor(NodeKind.MaterializeForSet))

        assertFalse(NodeKind.isAccessor(NodeKind.Variable))
        assertFalse(NodeKind.isAccessor(NodeKind.Function))
    }

    @Test
    fun `all node kinds are unique`() {
        val kinds = NodeKind.entries
        val uniqueNames = kinds.map { it.name }.toSet()
        kotlin.test.assertEquals(kinds.size, uniqueNames.size, "All NodeKind entries should have unique names")
    }

    @Test
    fun `node kind count exceeds 160`() {
        // As per the plan, there should be 160+ node kinds
        assertTrue(
            NodeKind.entries.size >= 160,
            "Expected at least 160 node kinds, got ${NodeKind.entries.size}"
        )
    }
}

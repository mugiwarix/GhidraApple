package lol.fairplay.ghidraapple.core.swift.demangling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NodeTest {

    @Test
    fun `create node with kind only`() {
        val node = Node.create(NodeKind.Global)
        assertEquals(NodeKind.Global, node.kind)
        assertFalse(node.hasText)
        assertFalse(node.hasIndex)
        assertEquals(0, node.numChildren)
    }

    @Test
    fun `create node with text payload`() {
        val node = Node.create(NodeKind.Identifier, "myFunction")
        assertEquals(NodeKind.Identifier, node.kind)
        assertTrue(node.hasText)
        assertEquals("myFunction", node.text)
        assertFalse(node.hasIndex)
    }

    @Test
    fun `create node with index payload`() {
        val node = Node.create(NodeKind.Index, 42L)
        assertEquals(NodeKind.Index, node.kind)
        assertTrue(node.hasIndex)
        assertEquals(42L, node.index)
        assertFalse(node.hasText)
    }

    @Test
    fun `create node with int index payload`() {
        val node = Node.create(NodeKind.Index, 42)
        assertEquals(42L, node.index)
    }

    @Test
    fun `create node with one child`() {
        val child = Node.create(NodeKind.Identifier, "test")
        val parent = Node.createWithChild(NodeKind.Type, child)

        assertEquals(NodeKind.Type, parent.kind)
        assertEquals(1, parent.numChildren)
        assertEquals(child, parent.getFirstChild())
        assertEquals(child, parent.getChild(0))
    }

    @Test
    fun `create node with multiple children`() {
        val child1 = Node.create(NodeKind.Module, "MyModule")
        val child2 = Node.create(NodeKind.Identifier, "MyClass")

        val node = Node.createWithChildren(NodeKind.Class, child1, child2)

        assertEquals(2, node.numChildren)
        assertEquals(child1, node.getChild(0))
        assertEquals(child2, node.getChild(1))
        assertEquals(child1, node.getFirstChild())
        assertEquals(child2, node.getLastChild())
    }

    @Test
    fun `create node with children list`() {
        val children = listOf(
            Node.create(NodeKind.Module, "Swift"),
            Node.create(NodeKind.Identifier, "Array")
        )
        val node = Node.createWithChildren(NodeKind.Structure, children)

        assertEquals(2, node.numChildren)
        assertEquals("Swift", node.getChild(0).text)
        assertEquals("Array", node.getChild(1).text)
    }

    @Test
    fun `add child to node`() {
        val parent = Node.create(NodeKind.Function)
        val child = Node.create(NodeKind.Type)

        assertFalse(parent.hasChildren())
        parent.addChild(child)
        assertTrue(parent.hasChildren())
        assertEquals(1, parent.numChildren)
    }

    @Test
    fun `remove child from node`() {
        val parent = Node.create(NodeKind.Tuple)
        parent.addChild(Node.create(NodeKind.TupleElement))
        parent.addChild(Node.create(NodeKind.TupleElement))
        parent.addChild(Node.create(NodeKind.TupleElement))

        assertEquals(3, parent.numChildren)
        parent.removeChildAt(1)
        assertEquals(2, parent.numChildren)
    }

    @Test
    fun `replace child in node`() {
        val child1 = Node.create(NodeKind.Identifier, "original")
        val child2 = Node.create(NodeKind.Identifier, "replacement")
        val parent = Node.createWithChild(NodeKind.Type, child1)

        parent.replaceChild(0, child2)
        assertEquals("replacement", parent.getFirstChild().text)
    }

    @Test
    fun `reverse children`() {
        val parent = Node.create(NodeKind.Tuple)
        parent.addChild(Node.create(NodeKind.Identifier, "a"))
        parent.addChild(Node.create(NodeKind.Identifier, "b"))
        parent.addChild(Node.create(NodeKind.Identifier, "c"))

        parent.reverseChildren()

        assertEquals("c", parent.getChild(0).text)
        assertEquals("b", parent.getChild(1).text)
        assertEquals("a", parent.getChild(2).text)
    }

    @Test
    fun `reverse children starting at index`() {
        val parent = Node.create(NodeKind.Tuple)
        parent.addChild(Node.create(NodeKind.Identifier, "a"))
        parent.addChild(Node.create(NodeKind.Identifier, "b"))
        parent.addChild(Node.create(NodeKind.Identifier, "c"))
        parent.addChild(Node.create(NodeKind.Identifier, "d"))

        parent.reverseChildren(startingAt = 2)

        assertEquals("a", parent.getChild(0).text)
        assertEquals("b", parent.getChild(1).text)
        assertEquals("d", parent.getChild(2).text)
        assertEquals("c", parent.getChild(3).text)
    }

    @Test
    fun `iterate over children`() {
        val parent = Node.create(NodeKind.Tuple)
        parent.addChild(Node.create(NodeKind.Identifier, "x"))
        parent.addChild(Node.create(NodeKind.Identifier, "y"))
        parent.addChild(Node.create(NodeKind.Identifier, "z"))

        val names = parent.map { it.text }
        assertEquals(listOf("x", "y", "z"), names)
    }

    @Test
    fun `find node by kind`() {
        val child1 = Node.create(NodeKind.Identifier, "test")
        val child2 = Node.create(NodeKind.FunctionType)
        val grandchild = Node.create(NodeKind.ReturnType)
        child2.addChild(grandchild)

        val root = Node.create(NodeKind.Function)
        root.addChild(child1)
        root.addChild(child2)

        // Find at depth 1
        val foundId = root.findByKind(NodeKind.Identifier, maxDepth = 2)
        assertEquals(child1, foundId)

        // Find at depth 2
        val foundReturn = root.findByKind(NodeKind.ReturnType, maxDepth = 3)
        assertEquals(grandchild, foundReturn)

        // Not found due to depth limit
        val notFound = root.findByKind(NodeKind.ReturnType, maxDepth = 1)
        assertNull(notFound)
    }

    @Test
    fun `getChildOrNull returns null for invalid index`() {
        val node = Node.create(NodeKind.Function)
        assertNull(node.getChildOrNull(0))
        assertNull(node.getChildOrNull(-1))
        assertNull(node.getChildOrNull(100))
    }

    @Test
    fun `isSimilarTo compares kind and payload`() {
        val node1 = Node.create(NodeKind.Identifier, "test")
        val node2 = Node.create(NodeKind.Identifier, "test")
        val node3 = Node.create(NodeKind.Identifier, "other")
        val node4 = Node.create(NodeKind.Module, "test")

        assertTrue(node1.isSimilarTo(node2))
        assertFalse(node1.isSimilarTo(node3))
        assertFalse(node1.isSimilarTo(node4))
    }

    @Test
    fun `deepEquals compares entire subtree`() {
        val tree1 = Node.create(NodeKind.Function)
        tree1.addChild(Node.create(NodeKind.Module, "Test"))
        tree1.addChild(Node.create(NodeKind.Identifier, "foo"))

        val tree2 = Node.create(NodeKind.Function)
        tree2.addChild(Node.create(NodeKind.Module, "Test"))
        tree2.addChild(Node.create(NodeKind.Identifier, "foo"))

        val tree3 = Node.create(NodeKind.Function)
        tree3.addChild(Node.create(NodeKind.Module, "Test"))
        tree3.addChild(Node.create(NodeKind.Identifier, "bar"))

        assertTrue(tree1.deepEquals(tree2))
        assertFalse(tree1.deepEquals(tree3))
    }

    @Test
    fun `equals uses deep equality`() {
        val node1 = Node.createWithChild(
            NodeKind.Type,
            Node.create(NodeKind.Identifier, "Int")
        )
        val node2 = Node.createWithChild(
            NodeKind.Type,
            Node.create(NodeKind.Identifier, "Int")
        )

        assertEquals(node1, node2)
        assertEquals(node1.hashCode(), node2.hashCode())
    }

    @Test
    fun `toString shows summary`() {
        val node = Node.create(NodeKind.Identifier, "hello")
        val str = node.toString()
        assertTrue(str.contains("Identifier"))
        assertTrue(str.contains("hello"))
    }

    @Test
    fun `dump produces readable tree output`() {
        val root = Node.create(NodeKind.Global)
        val func = Node.create(NodeKind.Function)
        func.addChild(Node.create(NodeKind.Module, "Test"))
        func.addChild(Node.create(NodeKind.Identifier, "myFunc"))
        root.addChild(func)

        val dump = root.dump()
        assertTrue(dump.contains("Global"))
        assertTrue(dump.contains("Function"))
        assertTrue(dump.contains("Module"))
        assertTrue(dump.contains("\"Test\""))
    }

    @Test
    fun `static deepEquals handles nulls`() {
        val node = Node.create(NodeKind.Type)

        assertTrue(Node.deepEquals(null, null))
        assertFalse(Node.deepEquals(node, null))
        assertFalse(Node.deepEquals(null, node))
        assertTrue(Node.deepEquals(node, node))
    }

    @Test
    fun `createWithTextAndChild creates node with both`() {
        val child = Node.create(NodeKind.ReturnType)
        val node = Node.createWithTextAndChild(NodeKind.Identifier, "test", child)

        assertEquals("test", node.text)
        assertEquals(1, node.numChildren)
        assertEquals(child, node.getFirstChild())
    }

    @Test
    fun `createWithIndexAndChild creates node with both`() {
        val child = Node.create(NodeKind.Type)
        val node = Node.createWithIndexAndChild(NodeKind.Index, 5L, child)

        assertEquals(5L, node.index)
        assertEquals(1, node.numChildren)
        assertEquals(child, node.getFirstChild())
    }
}

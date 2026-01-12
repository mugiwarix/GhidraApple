package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * Represents a node in the Swift demangled AST.
 *
 * Nodes can have different kinds of payloads:
 * - No payload (kind only)
 * - Text payload (e.g., identifiers, module names)
 * - Index payload (e.g., generic parameter indices)
 * - Children (other nodes)
 *
 * This class is designed to closely mirror Swift's Node class from Demangle.h
 * while being idiomatic Kotlin.
 */
class Node private constructor(
    val kind: NodeKind,
    private val textPayload: String? = null,
    private val indexPayload: Long? = null
) : Iterable<Node> {

    private val _children: MutableList<Node> = mutableListOf()

    /**
     * Returns true if this node has a text payload.
     */
    val hasText: Boolean get() = textPayload != null

    /**
     * Returns the text payload.
     * @throws IllegalStateException if this node has no text payload
     */
    val text: String
        get() = textPayload ?: throw IllegalStateException("Node $kind has no text payload")

    /**
     * Returns true if this node has an index payload.
     */
    val hasIndex: Boolean get() = indexPayload != null

    /**
     * Returns the index payload.
     * @throws IllegalStateException if this node has no index payload
     */
    val index: Long
        get() = indexPayload ?: throw IllegalStateException("Node $kind has no index payload")

    /**
     * Returns an immutable view of the children.
     */
    val children: List<Node> get() = _children

    /**
     * Returns the number of children.
     */
    val numChildren: Int get() = _children.size

    /**
     * Returns true if this node has any children.
     */
    fun hasChildren(): Boolean = _children.isNotEmpty()

    /**
     * Returns the child at the given index.
     * @throws IndexOutOfBoundsException if index is out of bounds
     */
    fun getChild(index: Int): Node = _children[index]

    /**
     * Returns the child at the given index, or null if out of bounds.
     */
    fun getChildOrNull(index: Int): Node? = _children.getOrNull(index)

    /**
     * Returns the first child.
     * @throws NoSuchElementException if there are no children
     */
    fun getFirstChild(): Node = _children.first()

    /**
     * Returns the last child.
     * @throws NoSuchElementException if there are no children
     */
    fun getLastChild(): Node = _children.last()

    /**
     * Adds a child node. Used during tree construction.
     */
    fun addChild(child: Node) {
        _children.add(child)
    }

    /**
     * Removes the child at the given position.
     */
    fun removeChildAt(pos: Int) {
        _children.removeAt(pos)
    }

    /**
     * Replaces the child at the given position.
     */
    fun replaceChild(pos: Int, child: Node) {
        _children[pos] = child
    }

    /**
     * Reverses the order of children starting at the given index.
     */
    fun reverseChildren(startingAt: Int = 0) {
        if (startingAt >= _children.size) return
        val subList = _children.subList(startingAt, _children.size)
        subList.reverse()
    }

    /**
     * Finds a node by its kind, traversing depth-first.
     * @param kind The kind to search for
     * @param maxDepth Maximum depth to search
     * @return The first matching node, or null if not found
     */
    fun findByKind(kind: NodeKind, maxDepth: Int): Node? {
        if (this.kind == kind) return this
        if (maxDepth <= 0) return null
        for (child in _children) {
            val found = child.findByKind(kind, maxDepth - 1)
            if (found != null) return found
        }
        return null
    }

    /**
     * Provides iterator support for iterating over children.
     */
    override fun iterator(): Iterator<Node> = _children.iterator()

    /**
     * Returns true if this node is similar to another (same kind and payload, but not recursively).
     */
    fun isSimilarTo(other: Node): Boolean {
        if (kind != other.kind) return false
        if (textPayload != other.textPayload) return false
        if (indexPayload != other.indexPayload) return false
        return _children.size == other._children.size
    }

    /**
     * Deep equality comparison of two nodes.
     */
    fun deepEquals(other: Node?): Boolean {
        if (other == null) return false
        if (this === other) return true
        if (!isSimilarTo(other)) return false
        for (i in _children.indices) {
            if (!_children[i].deepEquals(other._children[i])) return false
        }
        return true
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Node) return false
        return deepEquals(other)
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + (textPayload?.hashCode() ?: 0)
        result = 31 * result + (indexPayload?.hashCode() ?: 0)
        result = 31 * result + _children.hashCode()
        return result
    }

    override fun toString(): String = buildString {
        append("Node(")
        append(kind)
        if (textPayload != null) append(", text=\"$textPayload\"")
        if (indexPayload != null) append(", index=$indexPayload")
        if (_children.isNotEmpty()) append(", children=${_children.size}")
        append(")")
    }

    /**
     * Returns a multi-line string representation of this node and its children.
     */
    fun dump(indent: Int = 0): String = buildString {
        append("  ".repeat(indent))
        append(kind.name)
        if (textPayload != null) append(" \"$textPayload\"")
        if (indexPayload != null) append(" #$indexPayload")
        appendLine()
        for (child in _children) {
            append(child.dump(indent + 1))
        }
    }

    /**
     * Returns a multi-line string representation in the same format as `swift demangle -expand`.
     * This format is useful for comparing our output with the reference Swift implementation.
     *
     * Example output:
     * ```
     * kind=Global
     *   kind=ProtocolDescriptor
     *     kind=Type
     *       kind=Protocol
     *         kind=Module, text="AppIntents"
     *         kind=Identifier, text="AppShortcutsProvider"
     * ```
     */
    fun expand(indent: Int = 0): String = buildString {
        append("  ".repeat(indent))
        append("kind=$kind")
        if (textPayload != null) append(", text=\"$textPayload\"")
        if (indexPayload != null) append(", index=$indexPayload")
        appendLine()
        for (child in _children) {
            append(child.expand(indent + 1))
        }
    }

    companion object {
        /**
         * Creates a node with only a kind (no payload).
         */
        fun create(kind: NodeKind): Node = Node(kind)

        /**
         * Creates a node with a text payload.
         */
        fun create(kind: NodeKind, text: String): Node = Node(kind, textPayload = text)

        /**
         * Creates a node with an index payload.
         */
        fun create(kind: NodeKind, index: Long): Node = Node(kind, indexPayload = index)

        /**
         * Creates a node with an index payload (Int overload).
         */
        fun create(kind: NodeKind, index: Int): Node = create(kind, index.toLong())

        /**
         * Creates a node with one child.
         */
        fun createWithChild(kind: NodeKind, child: Node): Node =
            Node(kind).also { it.addChild(child) }

        /**
         * Creates a node with two children.
         */
        fun createWithChildren(kind: NodeKind, child1: Node, child2: Node): Node =
            Node(kind).also {
                it.addChild(child1)
                it.addChild(child2)
            }

        /**
         * Creates a node with three children.
         */
        fun createWithChildren(kind: NodeKind, child1: Node, child2: Node, child3: Node): Node =
            Node(kind).also {
                it.addChild(child1)
                it.addChild(child2)
                it.addChild(child3)
            }

        /**
         * Creates a node with four children.
         */
        fun createWithChildren(
            kind: NodeKind,
            child1: Node,
            child2: Node,
            child3: Node,
            child4: Node
        ): Node = Node(kind).also {
            it.addChild(child1)
            it.addChild(child2)
            it.addChild(child3)
            it.addChild(child4)
        }

        /**
         * Creates a node with a variable number of children.
         */
        fun createWithChildren(kind: NodeKind, vararg children: Node): Node =
            Node(kind).also { node ->
                children.forEach { node.addChild(it) }
            }

        /**
         * Creates a node with children from a list.
         */
        fun createWithChildren(kind: NodeKind, children: List<Node>): Node =
            Node(kind).also { node ->
                children.forEach { node.addChild(it) }
            }

        /**
         * Creates a node with a text payload and one child.
         */
        fun createWithTextAndChild(kind: NodeKind, text: String, child: Node): Node =
            Node(kind, textPayload = text).also { it.addChild(child) }

        /**
         * Creates a node with an index payload and one child.
         */
        fun createWithIndexAndChild(kind: NodeKind, index: Long, child: Node): Node =
            Node(kind, indexPayload = index).also { it.addChild(child) }

        /**
         * Deep equality check for potentially null nodes.
         */
        fun deepEquals(lhs: Node?, rhs: Node?): Boolean {
            if (lhs === rhs) return true
            if (lhs == null || rhs == null) return false
            return lhs.deepEquals(rhs)
        }
    }
}

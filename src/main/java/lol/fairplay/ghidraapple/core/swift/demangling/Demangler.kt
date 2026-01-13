package lol.fairplay.ghidraapple.core.swift.demangling

import lol.fairplay.ghidraapple.core.swift.demangling.ManglingUtils.isDigit
import lol.fairplay.ghidraapple.core.swift.demangling.ManglingUtils.isLetter
import lol.fairplay.ghidraapple.core.swift.demangling.ManglingUtils.isLowercase
import lol.fairplay.ghidraapple.core.swift.demangling.ManglingUtils.isUppercase

/**
 * Swift symbol demangler - converts mangled Swift names to an AST.
 *
 * This is a port of Swift's Demangler.cpp to Kotlin.
 * See: https://github.com/apple/swift/blob/main/lib/Demangling/Demangler.cpp
 */
class Demangler {

    // Input state
    private var text: String = ""
    private var pos: Int = 0

    // Working state
    private val nodeStack = ArrayDeque<Node>()
    private val substitutions = mutableListOf<Node>()

    // Word substitutions for identifier parsing (max 26)
    private val words = arrayOfNulls<String>(MAX_NUM_WORDS)
    private var numWords = 0

    // Configuration
    private var isOldFunctionTypeMangling = false

    /**
     * Symbolic reference resolver - called when demangling symbolic references.
     * The resolver receives (kind, directness, value, offset) and returns a resolved node.
     */
    var symbolicReferenceResolver: ((SymbolicReferenceKind, Directness, Int, Int) -> Node?)? = null

    /**
     * Clears all state for reuse.
     */
    fun clear() {
        text = ""
        pos = 0
        nodeStack.clear()
        substitutions.clear()
        words.fill(null)
        numWords = 0
        isOldFunctionTypeMangling = false
    }

    // ===== Entry Points =====

    /**
     * Demangles a full Swift symbol.
     *
     * @param mangledName The mangled symbol name (e.g., "$s4test3fooyyF")
     * @return The demangled AST with a Global node as root, or null on failure
     */
    fun demangleSymbol(mangledName: String): Node? {
        return demangleSymbolImpl(mangledName, allowPartial = false)
    }

    /**
     * Demangles a full Swift symbol, allowing partial results.
     *
     * When parsing fails partway through the symbol, this returns whatever
     * was successfully parsed along with an UnknownManglingNode marker
     * containing the remaining unparsed portion.
     *
     * This is useful for getting partial information from symbols that use
     * unsupported Swift features.
     *
     * @param mangledName The mangled symbol name (e.g., "$s4test3fooyyF")
     * @return The demangled AST with a Global node as root, or null if
     *         even the prefix is invalid
     */
    fun demangleSymbolPartial(mangledName: String): Node? {
        return demangleSymbolImpl(mangledName, allowPartial = true)
    }

    private fun demangleSymbolImpl(mangledName: String, allowPartial: Boolean): Node? {
        clear()
        text = mangledName
        pos = 0

        // Check for valid prefix
        val prefixLength = ManglingUtils.getManglingPrefixLength(mangledName)
        if (prefixLength == 0) return null

        isOldFunctionTypeMangling = mangledName.startsWith("_T")
        pos = prefixLength

        // Parse all nodes
        val parseComplete = parseAndPushNodes()

        // If parsing failed and we don't allow partial results, return null
        if (!parseComplete && !allowPartial) return null

        // Build the result tree
        val topLevel = createNode(NodeKind.Global)

        // Pop suffix if present
        val suffix = popNode(NodeKind.Suffix)

        // Pop function attributes and build hierarchy
        var parent = topLevel
        while (true) {
            val funcAttr = popNode { isFunctionAttr(it) } ?: break
            parent.addChild(funcAttr)
            if (funcAttr.kind == NodeKind.PartialApplyForwarder ||
                funcAttr.kind == NodeKind.PartialApplyObjCForwarder
            ) {
                parent = funcAttr
            }
        }

        // Add remaining nodes
        for (node in nodeStack) {
            when (node.kind) {
                NodeKind.Type -> {
                    if (node.numChildren > 0) {
                        parent.addChild(node.getFirstChild())
                    }
                }
                else -> parent.addChild(node)
            }
        }

        if (suffix != null) {
            topLevel.addChild(suffix)
        }

        // If parsing was incomplete, add a marker with the unparsed remainder
        if (!parseComplete && pos < text.length) {
            val remainder = text.substring(pos)
            val marker = createNode(NodeKind.Suffix, "<<UNPARSED: $remainder>>")
            topLevel.addChild(marker)
        }

        if (topLevel.numChildren == 0) return null

        return topLevel
    }

    /**
     * Demangles a type mangling (without the symbol prefix).
     *
     * @param mangledType The mangled type string
     * @return The demangled type node, or null on failure
     */
    fun demangleType(mangledType: String): Node? {
        clear()
        text = mangledType
        pos = 0

        if (!parseAndPushNodes()) return null

        val result = popNode() ?: return null

        // Valid only if it was the only node on the stack
        if (popNode() != null) return null

        return result
    }

    // ===== Parsing Core =====

    private fun parseAndPushNodes(): Boolean {
        while (pos < text.length) {
            // Handle NUL in the middle of string
            if (peekChar() == '\u0000') return true

            val node = demangleOperator() ?: return false
            pushNode(node)
        }
        return true
    }

    // ===== Character Access =====

    private fun peekChar(): Char? = text.getOrNull(pos)

    private fun nextChar(): Char {
        if (pos >= text.length) return '\u0000'
        return text[pos++]
    }

    private fun nextIf(c: Char): Boolean {
        if (peekChar() == c) {
            pos++
            return true
        }
        return false
    }

    private fun pushBack() {
        if (pos > 0) pos--
    }

    private fun consumeAll(): String {
        val result = text.substring(pos)
        pos = text.length
        return result
    }

    // ===== Stack Operations =====

    private fun pushNode(node: Node) {
        nodeStack.addLast(node)
    }

    private fun popNode(): Node? {
        return nodeStack.removeLastOrNull()
    }

    private fun popNode(kind: NodeKind): Node? {
        val node = nodeStack.lastOrNull() ?: return null
        if (node.kind != kind) return null
        return nodeStack.removeLast()
    }

    private inline fun popNode(predicate: (NodeKind) -> Boolean): Node? {
        val node = nodeStack.lastOrNull() ?: return null
        if (!predicate(node.kind)) return null
        return nodeStack.removeLast()
    }

    // ===== Substitution Management =====

    private fun addSubstitution(node: Node) {
        substitutions.add(node)
    }

    // ===== Node Creation Helpers =====

    private fun createNode(kind: NodeKind): Node = Node.create(kind)

    private fun createNode(kind: NodeKind, text: String): Node = Node.create(kind, text)

    private fun createNode(kind: NodeKind, index: Long): Node = Node.create(kind, index)

    private fun createNode(kind: NodeKind, index: Int): Node = Node.create(kind, index.toLong())

    private fun createWithChild(kind: NodeKind, child: Node?): Node? {
        if (child == null) return null
        return Node.createWithChild(kind, child)
    }

    private fun createWithChildren(kind: NodeKind, child1: Node?, child2: Node?): Node? {
        if (child1 == null || child2 == null) return null
        return Node.createWithChildren(kind, child1, child2)
    }

    private fun createWithChildren(kind: NodeKind, child1: Node?, child2: Node?, child3: Node?): Node? {
        if (child1 == null || child2 == null || child3 == null) return null
        return Node.createWithChildren(kind, child1, child2, child3)
    }

    private fun createWithChildren(
        kind: NodeKind,
        child1: Node?,
        child2: Node?,
        child3: Node?,
        child4: Node?
    ): Node? {
        if (child1 == null || child2 == null || child3 == null || child4 == null) return null
        return Node.createWithChildren(kind, child1, child2, child3, child4)
    }

    private fun createType(child: Node?): Node? {
        return createWithChild(NodeKind.Type, child)
    }

    private fun addChild(parent: Node?, child: Node?): Node? {
        if (parent == null || child == null) return null
        parent.addChild(child)
        return parent
    }

    private fun changeKind(node: Node?, newKind: NodeKind): Node? {
        if (node == null) return null
        val newNode = when {
            node.hasText -> createNode(newKind, node.text)
            node.hasIndex -> createNode(newKind, node.index)
            else -> createNode(newKind)
        }
        for (child in node) {
            newNode.addChild(child)
        }
        return newNode
    }

    // ===== Parsing Primitives =====

    /**
     * Parses a natural number (sequence of digits).
     * Returns -1000 on failure.
     */
    private fun demangleNatural(): Int {
        if (peekChar()?.isDigit() != true) return -1000

        var num = 0
        while (true) {
            val c = peekChar() ?: break
            if (!c.isDigit()) break
            val newNum = (10 * num) + (c - '0')
            if (newNum < num) return -1000 // overflow
            num = newNum
            nextChar()
        }
        return num
    }

    /**
     * Parses an index: "_" = 0, "<nat>_" = nat+1.
     * Returns -1000 on failure.
     */
    private fun demangleIndex(): Int {
        if (nextIf('_')) return 0
        val num = demangleNatural()
        if (num >= 0 && nextIf('_')) return num + 1
        return -1000
    }

    private fun demangleIndexAsNode(): Node? {
        val idx = demangleIndex()
        if (idx >= 0) return createNode(NodeKind.Number, idx)
        return null
    }

    // ===== Identifier Parsing =====

    /**
     * Parses an identifier with optional word substitutions and Punycode.
     */
    private fun demangleIdentifier(): Node? {
        var hasWordSubsts = false
        var isPunycoded = false

        val c = peekChar() ?: return null
        if (!c.isDigit()) return null

        if (c == '0') {
            nextChar()
            if (peekChar() == '0') {
                nextChar()
                isPunycoded = true
            } else {
                hasWordSubsts = true
            }
        }

        val identifier = StringBuilder()

        do {
            // Process word substitutions
            while (hasWordSubsts && peekChar()?.isLetter() == true) {
                val ch = nextChar()
                val wordIdx: Int
                if (ch.isLowercase()) {
                    wordIdx = ch - 'a'
                } else {
                    wordIdx = ch - 'A'
                    hasWordSubsts = false
                }
                if (wordIdx >= numWords) return null
                identifier.append(words[wordIdx])
            }

            if (nextIf('0')) break

            val numChars = demangleNatural()
            if (numChars <= 0) return null

            if (isPunycoded) nextIf('_')

            if (pos + numChars > text.length) return null

            val slice = text.substring(pos, pos + numChars)

            if (isPunycoded) {
                val decoded = Punycode.decode(slice) ?: return null
                identifier.append(decoded)
            } else {
                identifier.append(slice)
                // Extract words for future substitutions
                extractWords(slice)
            }
            pos += numChars
        } while (hasWordSubsts)

        if (identifier.isEmpty()) return null

        val ident = createNode(NodeKind.Identifier, identifier.toString())
        addSubstitution(ident)
        return ident
    }

    /**
     * Extracts words from a slice for word substitutions.
     */
    private fun extractWords(slice: String) {
        var wordStartPos = -1
        for (idx in 0..slice.length) {
            val c = if (idx < slice.length) slice[idx] else '\u0000'
            val prevC = if (idx > 0) slice[idx - 1] else '\u0000'

            if (wordStartPos >= 0 && isWordEnd(c, prevC)) {
                if (idx - wordStartPos >= 2 && numWords < MAX_NUM_WORDS) {
                    words[numWords++] = slice.substring(wordStartPos, idx)
                }
                wordStartPos = -1
            }
            if (wordStartPos < 0 && isWordStart(c)) {
                wordStartPos = idx
            }
        }
    }

    private fun isWordStart(c: Char): Boolean {
        // Matches Swift: !isDigit(ch) && ch != '_' && ch != 0
        return !c.isDigit() && c != '_' && c != '\u0000'
    }

    private fun isWordEnd(c: Char, prevC: Char): Boolean {
        // Word ends at underscore or null terminator
        if (c == '_' || c == '\u0000') return true
        // Transition from non-uppercase to uppercase ends word (camelCase boundary)
        if (!prevC.isUppercase() && c.isUppercase()) return true
        return false
    }

    // ===== Operator Identifier =====

    private fun demangleOperatorIdentifier(): Node? {
        val ident = popNode(NodeKind.Identifier) ?: return null

        val opCharTable = "& @/= >    <*!|+?%-~   ^ ."

        val opStr = StringBuilder()
        for (c in ident.text) {
            if (c.code < 0 || c.code > 127) {
                // Pass through Unicode
                opStr.append(c)
                continue
            }
            if (!c.isLowercase()) return null
            val o = opCharTable.getOrNull(c - 'a') ?: return null
            if (o == ' ') return null
            opStr.append(o)
        }

        return when (nextChar()) {
            'i' -> createNode(NodeKind.InfixOperator, opStr.toString())
            'p' -> createNode(NodeKind.PrefixOperator, opStr.toString())
            'P' -> createNode(NodeKind.PostfixOperator, opStr.toString())
            else -> null
        }
    }

    // ===== Context and Type Popping =====

    private fun popModule(): Node? {
        popNode(NodeKind.Identifier)?.let { return changeKind(it, NodeKind.Module) }
        return popNode(NodeKind.Module)
    }

    private fun popContext(): Node? {
        popModule()?.let { return it }

        popNode(NodeKind.Type)?.let { ty ->
            if (ty.numChildren != 1) return null
            val child = ty.getFirstChild()
            if (!NodeKind.isContext(child.kind)) return null
            return child
        }

        return popNode { NodeKind.isContext(it) }
    }

    private fun popTypeAndGetChild(): Node? {
        val ty = popNode(NodeKind.Type) ?: return null
        if (ty.numChildren != 1) return null
        return ty.getFirstChild()
    }

    private fun popTypeAndGetAnyGeneric(): Node? {
        val child = popTypeAndGetChild() ?: return null
        if (isAnyGeneric(child.kind)) return child
        return null
    }

    private fun popProtocol(): Node? {
        // First try to pop a Type node containing a Protocol
        popNode(NodeKind.Type)?.let { ty ->
            if (ty.numChildren >= 1) {
                val child = ty.getFirstChild()
                if (child.kind == NodeKind.Protocol ||
                    child.kind == NodeKind.ProtocolSymbolicReference
                ) {
                    return ty
                }
            }
            // Put it back if it's not a protocol type
            pushNode(ty)
        }

        // Try symbolic references - wrap them in Type to match Swift's AST
        popNode(NodeKind.ProtocolSymbolicReference)?.let { return createType(it) }
        popNode(NodeKind.ObjectiveCProtocolSymbolicReference)?.let { return createType(it) }

        // Fallback: construct a Protocol from name and context
        val name = popNode { isDeclName(it) } ?: return null
        val ctx = popContext()
        val proto = createNode(NodeKind.Protocol)
        if (ctx != null) proto.addChild(ctx)
        proto.addChild(name)
        return createType(proto)
    }

    // ===== Standard Substitutions =====

    private fun createSwiftType(typeKind: NodeKind, name: String): Node {
        val type = createType(
            createWithChildren(
                typeKind,
                createNode(NodeKind.Module, STDLIB_NAME),
                createNode(NodeKind.Identifier, name)
            )
        )!!
        addSubstitution(type)
        return type
    }

    private fun demangleStandardSubstitution(): Node? {
        return when (nextChar()) {
            'o' -> createNode(NodeKind.Module, MANGLING_MODULE_OBJC)
            'C' -> createNode(NodeKind.Module, MANGLING_MODULE_CLANG_IMPORTER)
            'g' -> {
                // Optional<T> sugar
                val elemType = popNode(NodeKind.Type) ?: return null
                val optionalTy = createType(
                    createWithChildren(
                        NodeKind.BoundGenericEnum,
                        createSwiftType(NodeKind.Enum, "Optional"),
                        createWithChild(NodeKind.TypeList, elemType)
                    )
                )
                if (optionalTy != null) addSubstitution(optionalTy)
                optionalTy
            }
            else -> {
                pushBack()
                val repeatCount = demangleNatural().let { if (it < 0) 0 else it }
                if (repeatCount > MAX_REPEAT_COUNT) return null

                val secondLevelSubstitution = nextIf('c')
                val node = createStandardSubstitution(nextChar(), secondLevelSubstitution) ?: return null

                // Push repeated nodes
                repeat(repeatCount - 1) {
                    pushNode(node)
                }
                node
            }
        }
    }

    private fun createStandardSubstitution(subst: Char, secondLevel: Boolean): Node? {
        if (!secondLevel) {
            return when (subst) {
                // Structures
                'A' -> createSwiftType(NodeKind.Structure, "AutoreleasingUnsafeMutablePointer")
                'a' -> createSwiftType(NodeKind.Structure, "Array")
                'b' -> createSwiftType(NodeKind.Structure, "Bool")
                'D' -> createSwiftType(NodeKind.Structure, "Dictionary")
                'd' -> createSwiftType(NodeKind.Structure, "Double")
                'f' -> createSwiftType(NodeKind.Structure, "Float")
                'h' -> createSwiftType(NodeKind.Structure, "Set")
                'I' -> createSwiftType(NodeKind.Structure, "DefaultIndices")
                'i' -> createSwiftType(NodeKind.Structure, "Int")
                'J' -> createSwiftType(NodeKind.Structure, "Character")
                'N' -> createSwiftType(NodeKind.Structure, "ClosedRange")
                'n' -> createSwiftType(NodeKind.Structure, "Range")
                'O' -> createSwiftType(NodeKind.Structure, "ObjectIdentifier")
                'P' -> createSwiftType(NodeKind.Structure, "UnsafePointer")
                'p' -> createSwiftType(NodeKind.Structure, "UnsafeMutablePointer")
                'R' -> createSwiftType(NodeKind.Structure, "UnsafeBufferPointer")
                'r' -> createSwiftType(NodeKind.Structure, "UnsafeMutableBufferPointer")
                'S' -> createSwiftType(NodeKind.Structure, "String")
                's' -> createSwiftType(NodeKind.Structure, "Substring")
                'u' -> createSwiftType(NodeKind.Structure, "UInt")
                'V' -> createSwiftType(NodeKind.Structure, "UnsafeRawPointer")
                'v' -> createSwiftType(NodeKind.Structure, "UnsafeMutableRawPointer")
                'W' -> createSwiftType(NodeKind.Structure, "UnsafeRawBufferPointer")
                'w' -> createSwiftType(NodeKind.Structure, "UnsafeMutableRawBufferPointer")
                // Enum
                'q' -> createSwiftType(NodeKind.Enum, "Optional")
                // Protocols
                'B' -> createSwiftType(NodeKind.Protocol, "BinaryFloatingPoint")
                'E' -> createSwiftType(NodeKind.Protocol, "Encodable")
                'e' -> createSwiftType(NodeKind.Protocol, "Decodable")
                'F' -> createSwiftType(NodeKind.Protocol, "FloatingPoint")
                'G' -> createSwiftType(NodeKind.Protocol, "RandomNumberGenerator")
                'H' -> createSwiftType(NodeKind.Protocol, "Hashable")
                'j' -> createSwiftType(NodeKind.Protocol, "Numeric")
                'K' -> createSwiftType(NodeKind.Protocol, "BidirectionalCollection")
                'k' -> createSwiftType(NodeKind.Protocol, "RandomAccessCollection")
                'L' -> createSwiftType(NodeKind.Protocol, "Comparable")
                'l' -> createSwiftType(NodeKind.Protocol, "Collection")
                'M' -> createSwiftType(NodeKind.Protocol, "MutableCollection")
                'm' -> createSwiftType(NodeKind.Protocol, "RangeReplaceableCollection")
                'Q' -> createSwiftType(NodeKind.Protocol, "Equatable")
                'T' -> createSwiftType(NodeKind.Protocol, "Sequence")
                't' -> createSwiftType(NodeKind.Protocol, "IteratorProtocol")
                'U' -> createSwiftType(NodeKind.Protocol, "UnsignedInteger")
                'X' -> createSwiftType(NodeKind.Protocol, "RangeExpression")
                'x' -> createSwiftType(NodeKind.Protocol, "Strideable")
                'Y' -> createSwiftType(NodeKind.Protocol, "RawRepresentable")
                'y' -> createSwiftType(NodeKind.Protocol, "StringProtocol")
                'Z' -> createSwiftType(NodeKind.Protocol, "SignedInteger")
                'z' -> createSwiftType(NodeKind.Protocol, "BinaryInteger")
                else -> null
            }
        } else {
            // Concurrency types (Sc<MANGLING>)
            return when (subst) {
                'A' -> createSwiftType(NodeKind.Protocol, "Actor")
                'C' -> createSwiftType(NodeKind.Structure, "CheckedContinuation")
                'c' -> createSwiftType(NodeKind.Structure, "UnsafeContinuation")
                'E' -> createSwiftType(NodeKind.Structure, "CancellationError")
                'e' -> createSwiftType(NodeKind.Structure, "UnownedSerialExecutor")
                'F' -> createSwiftType(NodeKind.Protocol, "Executor")
                'f' -> createSwiftType(NodeKind.Protocol, "SerialExecutor")
                'G' -> createSwiftType(NodeKind.Structure, "TaskGroup")
                'g' -> createSwiftType(NodeKind.Structure, "ThrowingTaskGroup")
                'h' -> createSwiftType(NodeKind.Protocol, "TaskExecutor")
                'I' -> createSwiftType(NodeKind.Protocol, "AsyncIteratorProtocol")
                'i' -> createSwiftType(NodeKind.Protocol, "AsyncSequence")
                'J' -> createSwiftType(NodeKind.Structure, "UnownedJob")
                'M' -> createSwiftType(NodeKind.Class, "MainActor")
                'P' -> createSwiftType(NodeKind.Structure, "TaskPriority")
                'S' -> createSwiftType(NodeKind.Structure, "AsyncStream")
                's' -> createSwiftType(NodeKind.Structure, "AsyncThrowingStream")
                'T' -> createSwiftType(NodeKind.Structure, "Task")
                't' -> createSwiftType(NodeKind.Structure, "UnsafeCurrentTask")
                else -> null
            }
        }
    }

    // ===== Multi-Substitutions =====

    private fun demangleMultiSubstitutions(): Node? {
        var repeatCount = -1

        while (true) {
            val c = nextChar()
            if (c == '\u0000') return null

            if (c.isLowercase()) {
                // Substitution with index < 26
                val node = pushMultiSubstitutions(repeatCount, c - 'a') ?: return null
                pushNode(node)
                repeatCount = -1
                continue
            }

            if (c.isUppercase()) {
                // The last substitution
                return pushMultiSubstitutions(repeatCount, c - 'A')
            }

            if (c == '_') {
                // Large index (> 26)
                val idx = repeatCount + 27
                if (idx < 0 || idx >= substitutions.size) return null
                return substitutions[idx]
            }

            pushBack()
            repeatCount = demangleNatural()
            if (repeatCount < 0) return null
        }
    }

    private fun pushMultiSubstitutions(repeatCount: Int, substIdx: Int): Node? {
        if (substIdx < 0 || substIdx >= substitutions.size) return null
        if (repeatCount > MAX_REPEAT_COUNT) return null

        val node = substitutions[substIdx]
        var count = repeatCount
        while (count-- > 1) {
            pushNode(node)
        }
        return node
    }

    // ===== Main Operator Dispatch =====

    private fun demangleOperator(): Node? {
        val c = nextChar()

        // Handle alignment padding
        if (c == '\u00FF') return demangleOperator()

        // Handle symbolic references
        if (c.code in 0x01..0x0C) {
            return demangleSymbolicReference(c.code)
        }

        return when (c) {
            'A' -> demangleMultiSubstitutions()
            'B' -> demangleBuiltinType()
            'C' -> demangleAnyGenericType(NodeKind.Class)
            'D' -> demangleTypeMangling()
            'E' -> demangleExtensionContext()
            'F' -> demanglePlainFunction()
            'G' -> demangleBoundGenericType()
            'H' -> demangleH()
            'I' -> demangleImplFunctionType()
            'K' -> createNode(NodeKind.ThrowsAnnotation)
            'L' -> demangleLocalIdentifier()
            'M' -> demangleMetatype()
            'N' -> createWithChild(NodeKind.TypeMetadata, popNode(NodeKind.Type))
            'O' -> demangleAnyGenericType(NodeKind.Enum)
            'P' -> demangleAnyGenericType(NodeKind.Protocol)
            'Q' -> demangleArchetype()
            'R' -> demangleGenericRequirement()
            'S' -> demangleStandardSubstitution()
            'T' -> demangleThunkOrSpecialization()
            'V' -> demangleAnyGenericType(NodeKind.Structure)
            'W' -> demangleWitness()
            'X' -> demangleSpecialType()
            'Y' -> demangleTypeAnnotation()
            'Z' -> createWithChild(NodeKind.Static, popNode { isEntity(it) })
            'a' -> demangleAnyGenericType(NodeKind.TypeAlias)
            'c' -> popFunctionType(NodeKind.FunctionType)
            'd' -> createNode(NodeKind.VariadicMarker)
            'f' -> demangleFunctionEntity()
            'g' -> demangleRetroactiveConformance()
            'h' -> createType(createWithChild(NodeKind.Shared, popTypeAndGetChild()))
            'i' -> demangleSubscript()
            'l' -> demangleGenericSignature(hasParamCounts = false)
            'm' -> createType(createWithChild(NodeKind.Metatype, popNode(NodeKind.Type)))
            'n' -> createType(createWithChild(NodeKind.Owned, popTypeAndGetChild()))
            'o' -> demangleOperatorIdentifier()
            'p' -> demangleProtocolListType()
            'q' -> createType(demangleGenericParamIndex())
            'r' -> demangleGenericSignature(hasParamCounts = true)
            's' -> createNode(NodeKind.Module, STDLIB_NAME)
            't' -> popTuple()
            'u' -> demangleGenericType()
            'v' -> demangleVariable()
            'w' -> demangleValueWitness()
            'x' -> createType(getDependentGenericParamType(0, 0))
            'y' -> createNode(NodeKind.EmptyList)
            'z' -> createType(createWithChild(NodeKind.InOut, popTypeAndGetChild()))
            '_' -> createNode(NodeKind.FirstElementMarker)
            '.' -> {
                pushBack()
                createNode(NodeKind.Suffix, consumeAll())
            }
            else -> {
                pushBack()
                demangleIdentifier()
            }
        }
    }

    // ===== Specialized Operator Handlers =====

    private fun demangleH(): Node? {
        return when (nextChar()) {
            'A' -> demangleDependentProtocolConformanceAssociated()
            'C' -> demangleConcreteProtocolConformance()
            'D' -> demangleDependentProtocolConformanceRoot()
            'I' -> demangleDependentProtocolConformanceInherited()
            'P' -> createWithChild(NodeKind.ProtocolConformanceRefInTypeModule, popProtocol())
            'p' -> createWithChild(NodeKind.ProtocolConformanceRefInProtocolModule, popProtocol())
            else -> {
                pushBack()
                pushBack()
                demangleIdentifier()
            }
        }
    }

    private fun demangleSymbolicReference(rawKind: Int): Node? {
        // Read 4 bytes as the reference value
        if (pos + 4 > text.length) return null

        var value = 0
        for (i in 0 until 4) {
            value = value or ((text[pos + i].code and 0xFF) shl (i * 8))
        }
        pos += 4

        // Map to kind and directness
        val (kind, direct) = when (rawKind) {
            0x01 -> SymbolicReferenceKind.Context to Directness.Direct
            0x02 -> SymbolicReferenceKind.Context to Directness.Indirect
            0x09 -> SymbolicReferenceKind.AccessorFunctionReference to Directness.Direct
            0x0A -> SymbolicReferenceKind.UniqueExtendedExistentialTypeShape to Directness.Direct
            0x0B -> SymbolicReferenceKind.NonUniqueExtendedExistentialTypeShape to Directness.Direct
            0x0C -> SymbolicReferenceKind.ObjectiveCProtocol to Directness.Direct
            else -> return null
        }

        // Use resolver if available
        val resolved = symbolicReferenceResolver?.invoke(kind, direct, value, pos - 4) ?: return null

        // Types register as substitutions
        if (kind == SymbolicReferenceKind.Context || kind == SymbolicReferenceKind.ObjectiveCProtocol) {
            if (resolved.kind != NodeKind.OpaqueTypeDescriptorSymbolicReference &&
                resolved.kind != NodeKind.OpaqueReturnTypeOf
            ) {
                addSubstitution(resolved)
            }
        }

        return resolved
    }

    // ===== Type Parsing =====

    private fun demangleTypeMangling(): Node? {
        val type = popNode(NodeKind.Type) ?: return null
        val labelList = popFunctionParamLabels(type)
        val typeMangling = createNode(NodeKind.TypeMangling)
        addChild(typeMangling, labelList)
        return addChild(typeMangling, type)
    }

    private fun demangleTypeAnnotation(): Node? {
        return when (nextChar()) {
            'a' -> createNode(NodeKind.AsyncAnnotation)
            'A' -> createNode(NodeKind.IsolatedAnyFunctionType)
            'b' -> createNode(NodeKind.ConcurrentFunctionType)
            'c' -> createWithChild(NodeKind.GlobalActorFunctionType, popTypeAndGetChild())
            'C' -> createNode(NodeKind.NonIsolatedCallerFunctionType)
            'i' -> createType(createWithChild(NodeKind.Isolated, popTypeAndGetChild()))
            'j' -> demangleDifferentiableFunctionType()
            'k' -> createType(createWithChild(NodeKind.NoDerivative, popTypeAndGetChild()))
            'K' -> createWithChild(NodeKind.TypedThrowsAnnotation, popTypeAndGetChild())
            't' -> createType(createWithChild(NodeKind.CompileTimeLiteral, popTypeAndGetChild()))
            'T' -> createNode(NodeKind.SendingResultFunctionType)
            'u' -> createType(createWithChild(NodeKind.Sending, popTypeAndGetChild()))
            else -> null
        }
    }

    private fun demangleAnyGenericType(kind: NodeKind): Node? {
        val name = popNode { isDeclName(it) }
        val ctx = popContext()
        val nTy = createType(createWithChildren(kind, ctx, name))
        if (nTy != null) addSubstitution(nTy)
        return nTy
    }

    private fun demangleExtensionContext(): Node? {
        val genSig = popNode(NodeKind.DependentGenericSignature)
        val module = popModule()
        val type = popTypeAndGetAnyGeneric()
        var ext = createWithChildren(NodeKind.Extension, module, type)
        if (genSig != null) {
            ext = addChild(ext, genSig)
        }
        return ext
    }

    private fun demanglePlainFunction(): Node? {
        val genSig = popNode(NodeKind.DependentGenericSignature)
        var type = popFunctionType(NodeKind.FunctionType)
        val labelList = popFunctionParamLabels(type)

        if (genSig != null) {
            type = createType(createWithChildren(NodeKind.DependentGenericType, genSig, type))
        }

        val name = popNode { isDeclName(it) }
        val ctx = popContext()

        return if (labelList != null) {
            createWithChildren(NodeKind.Function, ctx, name, labelList, type)
        } else {
            createWithChildren(NodeKind.Function, ctx, name, type)
        }
    }

    private fun popFunctionType(kind: NodeKind, hasClangType: Boolean = false): Node? {
        val funcType = createNode(kind)

        // Pop optional clang type
        if (hasClangType) {
            addChild(funcType, demangleClangType())
        }

        // Pop in reverse order of mangling
        addChild(funcType, popNode(NodeKind.SendingResultFunctionType))
        addChild(funcType, popNode { isFunctionIsolation(it) })
        addChild(funcType, popNode(NodeKind.DifferentiableFunctionType))
        addChild(funcType, popNode { it == NodeKind.ThrowsAnnotation || it == NodeKind.TypedThrowsAnnotation })
        addChild(funcType, popNode(NodeKind.ConcurrentFunctionType))
        addChild(funcType, popNode(NodeKind.AsyncAnnotation))

        // params-type
        val args = popFunctionParams(NodeKind.ArgumentTuple)
        if (args == null) return null
        funcType.addChild(args)

        // result-type
        val result = popFunctionParams(NodeKind.ReturnType)
        if (result == null) return null
        funcType.addChild(result)

        return createType(funcType)
    }

    private fun popFunctionParams(kind: NodeKind): Node? {
        val paramsType = if (popNode(NodeKind.EmptyList) != null) {
            createType(createNode(NodeKind.Tuple))
        } else {
            popNode(NodeKind.Type)
        }
        return createWithChild(kind, paramsType)
    }

    private fun popFunctionParamLabels(type: Node?): Node? {
        if (!isOldFunctionTypeMangling && popNode(NodeKind.EmptyList) != null) {
            return createNode(NodeKind.LabelList)
        }

        if (type == null || type.kind != NodeKind.Type) {
            return null
        }

        var funcType = type.getFirstChild()

        // Handle DependentGenericType wrapper
        if (funcType.kind == NodeKind.DependentGenericType && funcType.numChildren >= 2) {
            val innerType = funcType.getChild(1)
            if (innerType.kind == NodeKind.Type && innerType.numChildren > 0) {
                funcType = innerType.getFirstChild()
            }
        }

        if (funcType.kind != NodeKind.FunctionType &&
            funcType.kind != NodeKind.NoEscapeFunctionType) {
            return null
        }

        // Skip various function type annotations to find ArgumentTuple
        var firstChildIdx = 0
        while (firstChildIdx < funcType.numChildren) {
            val childKind = funcType.getChild(firstChildIdx).kind
            if (childKind == NodeKind.SendingResultFunctionType ||
                childKind == NodeKind.GlobalActorFunctionType ||
                childKind == NodeKind.IsolatedAnyFunctionType ||
                childKind == NodeKind.NonIsolatedCallerFunctionType ||
                childKind == NodeKind.DifferentiableFunctionType ||
                childKind == NodeKind.ThrowsAnnotation ||
                childKind == NodeKind.TypedThrowsAnnotation ||
                childKind == NodeKind.ConcurrentFunctionType ||
                childKind == NodeKind.AsyncAnnotation) {
                firstChildIdx++
            } else {
                break
            }
        }

        if (firstChildIdx >= funcType.numChildren) return null
        val parameterType = funcType.getChild(firstChildIdx)
        if (parameterType.kind != NodeKind.ArgumentTuple) return null

        val paramsType = parameterType.getFirstChild()
        if (paramsType.kind != NodeKind.Type) return null

        val params = paramsType.getFirstChild()
        val numParams = if (params.kind == NodeKind.Tuple) params.numChildren else 1

        if (numParams == 0) return null

        // Pop labels from the node stack
        val labelList = createNode(NodeKind.LabelList)
        for (i in 0 until numParams) {
            val label = popNode() ?: return null

            if (label.kind != NodeKind.Identifier &&
                label.kind != NodeKind.FirstElementMarker) {
                // Put it back if it's not a label
                pushNode(label)
                return null
            }
            labelList.addChild(label)
        }
        labelList.reverseChildren()
        return labelList
    }

    private fun isFunctionIsolation(kind: NodeKind): Boolean {
        return kind == NodeKind.GlobalActorFunctionType ||
            kind == NodeKind.IsolatedAnyFunctionType ||
            kind == NodeKind.NonIsolatedCallerFunctionType
    }

    private fun demangleClangType(): Node? {
        // Simplified - skip clang type parsing
        return null
    }

    // ===== Generic Types =====

    private fun demangleBoundGenericType(): Node? {
        val retroactiveConformances = popRetroactiveConformances()
        val typeListList = mutableListOf<Node>()

        // Build type lists from Type nodes on the stack
        if (!demangleBoundGenerics(typeListList)) return null

        val nominal = popTypeAndGetAnyGeneric() ?: return null
        val boundNode = buildBoundGenericType(nominal, typeListList, 0) ?: return null

        // Add retroactive conformances if present
        if (retroactiveConformances != null) {
            boundNode.addChild(retroactiveConformances)
        }

        val nTy = createType(boundNode)
        if (nTy != null) addSubstitution(nTy)
        return nTy
    }

    private fun popRetroactiveConformances(): Node? {
        var conformancesNode: Node? = null
        while (true) {
            val conformance = popNode(NodeKind.RetroactiveConformance) ?: break
            if (conformancesNode == null) {
                conformancesNode = createNode(NodeKind.TypeList)
            }
            conformancesNode.addChild(conformance)
        }
        conformancesNode?.reverseChildren()
        return conformancesNode
    }

    private fun demangleBoundGenerics(typeListList: MutableList<Node>): Boolean {
        while (true) {
            val typeList = createNode(NodeKind.TypeList)
            typeListList.add(0, typeList)

            // Pop Type nodes and add to this TypeList
            while (true) {
                val ty = popNode(NodeKind.Type) ?: break
                typeList.addChild(ty)
            }
            typeList.reverseChildren()

            // EmptyList marks end of generic args
            if (popNode(NodeKind.EmptyList) != null) break

            // FirstElementMarker separates nested generic arg lists
            if (popNode(NodeKind.FirstElementMarker) == null) return false
        }
        return true
    }

    private fun nodeConsumesGenericArgs(node: Node): Boolean {
        return when (node.kind) {
            NodeKind.Variable,
            NodeKind.Subscript,
            NodeKind.ImplicitClosure,
            NodeKind.ExplicitClosure,
            NodeKind.DefaultArgumentInitializer,
            NodeKind.Initializer,
            NodeKind.PropertyWrapperBackingInitializer,
            NodeKind.PropertyWrappedFieldInitAccessor,
            NodeKind.PropertyWrapperInitFromProjectedValue,
            NodeKind.Static -> false
            else -> true
        }
    }

    private fun buildBoundGenericType(nominal: Node?, typeListList: List<Node>, typeListIdx: Int): Node? {
        if (nominal == null) return null
        if (typeListIdx >= typeListList.size) return null

        // Handle symbolic references
        if (nominal.kind == NodeKind.TypeSymbolicReference ||
            nominal.kind == NodeKind.ProtocolSymbolicReference) {
            val remainingTypeList = createNode(NodeKind.TypeList)
            for (i in (typeListList.size - 1) downTo typeListIdx) {
                val list = typeListList[i]
                for (j in 0 until list.numChildren) {
                    remainingTypeList.addChild(list.getChild(j))
                }
            }
            return createWithChildren(NodeKind.BoundGenericOtherNominalType,
                createType(nominal), remainingTypeList)
        }

        if (nominal.numChildren == 0) return null
        val context = nominal.getChild(0)

        val consumesGenericArgs = nodeConsumesGenericArgs(nominal)
        val args = typeListList[typeListIdx]
        var nextIdx = typeListIdx
        if (consumesGenericArgs) nextIdx++

        var resultNominal = nominal

        // Recurse for nested generic contexts if there are more type lists
        if (nextIdx < typeListList.size) {
            val boundParent = if (context.kind == NodeKind.Extension) {
                val extType = if (context.numChildren >= 2) context.getChild(1) else null
                val boundExtType = buildBoundGenericType(extType, typeListList, nextIdx)
                val ext = createWithChildren(NodeKind.Extension, context.getChild(0), boundExtType)
                if (context.numChildren == 3) {
                    ext?.addChild(context.getChild(2))
                }
                ext
            } else {
                buildBoundGenericType(context, typeListList, nextIdx)
            }

            // Rebuild nominal with new parent
            val newNominal = createWithChild(nominal.kind, boundParent) ?: return null
            for (i in 1 until nominal.numChildren) {
                newNominal.addChild(nominal.getChild(i))
            }
            resultNominal = newNominal
        }

        if (!consumesGenericArgs) return resultNominal

        // No args at this level = nothing to do
        if (args.numChildren == 0) return resultNominal

        // Check if this is a nested type (has more than just context as children)
        // For nested types like Dictionary.Keys<A, B>, the args belong to the parent (Dictionary),
        // not the nested type (Keys). So we build: Structure(BoundGenericStructure(Dictionary, args), Identifier("Keys"))
        if (resultNominal.numChildren > 1) {
            val nominalContext = resultNominal.getChild(0)
            val contextBoundKind = when (nominalContext.kind) {
                NodeKind.Class -> NodeKind.BoundGenericClass
                NodeKind.Structure -> NodeKind.BoundGenericStructure
                NodeKind.Enum -> NodeKind.BoundGenericEnum
                NodeKind.Protocol -> NodeKind.BoundGenericProtocol
                NodeKind.OtherNominalType -> NodeKind.BoundGenericOtherNominalType
                NodeKind.TypeAlias -> NodeKind.BoundGenericTypeAlias
                else -> null
            }
            if (contextBoundKind != null) {
                // Apply generics to the context (parent type), not the whole nested type
                val boundContext = createWithChildren(contextBoundKind, createType(nominalContext), args)
                // Rebuild the nominal with the bound context as first child
                val newNominal = createWithChild(resultNominal.kind, boundContext) ?: return null
                for (i in 1 until resultNominal.numChildren) {
                    newNominal.addChild(resultNominal.getChild(i))
                }
                return newNominal
            }
        }

        val boundKind = when (resultNominal.kind) {
            NodeKind.Class -> NodeKind.BoundGenericClass
            NodeKind.Structure -> NodeKind.BoundGenericStructure
            NodeKind.Enum -> NodeKind.BoundGenericEnum
            NodeKind.Protocol -> NodeKind.BoundGenericProtocol
            NodeKind.OtherNominalType -> NodeKind.BoundGenericOtherNominalType
            NodeKind.TypeAlias -> NodeKind.BoundGenericTypeAlias
            NodeKind.Function, NodeKind.Constructor ->
                return createWithChildren(NodeKind.BoundGenericFunction, resultNominal, args)
            else -> return null
        }

        return createWithChildren(boundKind, createType(resultNominal), args)
    }

    private fun demangleGenericType(): Node? {
        val genSig = popNode(NodeKind.DependentGenericSignature) ?: return null
        val type = popNode(NodeKind.Type) ?: return null
        return createType(createWithChildren(NodeKind.DependentGenericType, genSig, type))
    }

    private fun demangleGenericSignature(hasParamCounts: Boolean): Node? {
        val sig = createNode(NodeKind.DependentGenericSignature)

        if (hasParamCounts) {
            while (!nextIf('l')) {
                var count = 0
                if (!nextIf('z')) {
                    count = demangleIndex() + 1
                    if (count < 0) return null
                }
                sig.addChild(createNode(NodeKind.DependentGenericParamCount, count))
            }
        } else {
            sig.addChild(createNode(NodeKind.DependentGenericParamCount, 1))
        }

        // Remember how many param counts we have
        val numCounts = sig.numChildren

        // Pop requirements
        while (true) {
            val req = popNode { isRequirement(it) } ?: break
            sig.addChild(req)
        }

        // Only reverse the requirements portion, keeping param counts in order at the front
        sig.reverseChildren(numCounts)

        return sig
    }

    private fun demangleGenericParamIndex(): Node? {
        if (nextIf('d')) {
            val depth = demangleIndex()
            val index = demangleIndex()
            if (depth < 0 || index < 0) return null
            // Depth is 1-indexed in Swift's output (d__ means depth=1, index=0)
            return getDependentGenericParamType(depth + 1, index)
        }
        if (nextIf('z')) {
            return getDependentGenericParamType(0, 0)
        }
        val index = demangleIndex()
        if (index < 0) return null
        return getDependentGenericParamType(0, index + 1)
    }

    private fun getDependentGenericParamType(depth: Int, index: Int): Node {
        return Node.createWithChildren(
            NodeKind.DependentGenericParamType,
            createNode(NodeKind.Index, depth),
            createNode(NodeKind.Index, index)
        )
    }

    // Type kinds for generic requirements
    private enum class ReqTypeKind { GENERIC, ASSOC, COMPOUND_ASSOC, SUBSTITUTION }

    // Constraint kinds for generic requirements
    private enum class ReqConstraintKind { PROTOCOL, BASE_CLASS, SAME_TYPE, SAME_SHAPE, LAYOUT, INVERSE }

    private fun demangleGenericRequirement(): Node? {
        var typeKind: ReqTypeKind
        var constraintKind: ReqConstraintKind
        var inverseKind: Node? = null

        when (nextChar()) {
            // Protocol conformance requirements
            'p' -> { constraintKind = ReqConstraintKind.PROTOCOL; typeKind = ReqTypeKind.ASSOC }
            'P' -> { constraintKind = ReqConstraintKind.PROTOCOL; typeKind = ReqTypeKind.COMPOUND_ASSOC }
            'Q' -> { constraintKind = ReqConstraintKind.PROTOCOL; typeKind = ReqTypeKind.SUBSTITUTION }

            // Base class requirements
            'c' -> { constraintKind = ReqConstraintKind.BASE_CLASS; typeKind = ReqTypeKind.ASSOC }
            'C' -> { constraintKind = ReqConstraintKind.BASE_CLASS; typeKind = ReqTypeKind.COMPOUND_ASSOC }
            'b' -> { constraintKind = ReqConstraintKind.BASE_CLASS; typeKind = ReqTypeKind.GENERIC }
            'B' -> { constraintKind = ReqConstraintKind.BASE_CLASS; typeKind = ReqTypeKind.SUBSTITUTION }

            // Same type requirements
            't' -> { constraintKind = ReqConstraintKind.SAME_TYPE; typeKind = ReqTypeKind.ASSOC }
            'T' -> { constraintKind = ReqConstraintKind.SAME_TYPE; typeKind = ReqTypeKind.COMPOUND_ASSOC }
            's' -> { constraintKind = ReqConstraintKind.SAME_TYPE; typeKind = ReqTypeKind.GENERIC }
            'S' -> { constraintKind = ReqConstraintKind.SAME_TYPE; typeKind = ReqTypeKind.SUBSTITUTION }

            // Same shape requirements
            'h' -> { constraintKind = ReqConstraintKind.SAME_SHAPE; typeKind = ReqTypeKind.GENERIC }

            // Layout requirements
            'm' -> { constraintKind = ReqConstraintKind.LAYOUT; typeKind = ReqTypeKind.ASSOC }
            'M' -> { constraintKind = ReqConstraintKind.LAYOUT; typeKind = ReqTypeKind.COMPOUND_ASSOC }
            'l' -> { constraintKind = ReqConstraintKind.LAYOUT; typeKind = ReqTypeKind.GENERIC }
            'L' -> { constraintKind = ReqConstraintKind.LAYOUT; typeKind = ReqTypeKind.SUBSTITUTION }

            // Inverse conformance requirements
            'i' -> {
                constraintKind = ReqConstraintKind.INVERSE
                typeKind = ReqTypeKind.GENERIC
                inverseKind = demangleIndexAsNode() ?: return null
            }
            'I' -> {
                constraintKind = ReqConstraintKind.INVERSE
                typeKind = ReqTypeKind.SUBSTITUTION
                inverseKind = demangleIndexAsNode() ?: return null
            }

            // Default: protocol conformance with generic param
            else -> {
                pushBack()
                constraintKind = ReqConstraintKind.PROTOCOL
                typeKind = ReqTypeKind.GENERIC
            }
        }

        // Get the constrained type based on type kind
        val constrTy: Node? = when (typeKind) {
            ReqTypeKind.GENERIC -> createType(demangleGenericParamIndex())
            ReqTypeKind.ASSOC -> {
                val ty = demangleAssociatedTypeSimple(demangleGenericParamIndex())
                if (ty != null) addSubstitution(ty)
                ty
            }
            ReqTypeKind.COMPOUND_ASSOC -> {
                val ty = demangleAssociatedTypeCompound(demangleGenericParamIndex())
                if (ty != null) addSubstitution(ty)
                ty
            }
            ReqTypeKind.SUBSTITUTION -> popNode(NodeKind.Type)
        }

        if (constrTy == null) return null

        // Build the requirement node based on constraint kind
        return when (constraintKind) {
            ReqConstraintKind.PROTOCOL -> {
                val proto = popProtocol() ?: return null
                createWithChildren(NodeKind.DependentGenericConformanceRequirement, constrTy, proto)
            }
            ReqConstraintKind.BASE_CLASS -> {
                val baseClass = popNode(NodeKind.Type) ?: return null
                createWithChildren(NodeKind.DependentGenericConformanceRequirement, constrTy, baseClass)
            }
            ReqConstraintKind.SAME_TYPE -> {
                val sameType = popNode(NodeKind.Type) ?: return null
                createWithChildren(NodeKind.DependentGenericSameTypeRequirement, constrTy, sameType)
            }
            ReqConstraintKind.SAME_SHAPE -> {
                val sameShape = popNode(NodeKind.Type) ?: return null
                createWithChildren(NodeKind.DependentGenericSameShapeRequirement, constrTy, sameShape)
            }
            ReqConstraintKind.LAYOUT -> {
                val layout = demangleLayoutConstraint() ?: return null
                createWithChildren(NodeKind.DependentGenericLayoutRequirement, constrTy, layout)
            }
            ReqConstraintKind.INVERSE -> {
                createWithChildren(NodeKind.DependentGenericInverseConformanceRequirement, constrTy, inverseKind!!)
            }
        }
    }

    private fun demangleAssociatedTypeSimple(base: Node?): Node? {
        val atName = popAssocTypeName() ?: return null
        val baseTy = if (base != null) createType(base) else popNode(NodeKind.Type)
        if (baseTy == null) return null
        return createType(createWithChildren(NodeKind.DependentMemberType, baseTy, atName))
    }

    private fun demangleAssociatedTypeCompound(base: Node?): Node? {
        val assocTyNames = mutableListOf<Node>()
        var firstElem = false
        do {
            firstElem = popNode(NodeKind.FirstElementMarker) != null
            val assocTyName = popAssocTypeName() ?: return null
            assocTyNames.add(assocTyName)
        } while (!firstElem)

        var baseTy = if (base != null) createType(base) else popNode(NodeKind.Type)
        if (baseTy == null) return null

        // Build up the dependent member type chain
        while (assocTyNames.isNotEmpty()) {
            val assocTy = assocTyNames.removeAt(assocTyNames.lastIndex)
            val depTy = createNode(NodeKind.DependentMemberType)
            depTy.addChild(baseTy!!)
            depTy.addChild(assocTy)
            baseTy = createType(depTy)
        }
        return baseTy
    }

    private fun popAssocTypeName(): Node? {
        // Try to pop a protocol type
        var proto = popNode(NodeKind.Type)
        if (proto != null && !isProtocolNode(proto)) {
            pushNode(proto)
            proto = null
        }

        // Try symbolic references if no protocol type
        if (proto == null) {
            proto = popNode(NodeKind.ProtocolSymbolicReference)
        }
        if (proto == null) {
            proto = popNode(NodeKind.ObjectiveCProtocolSymbolicReference)
        }

        val id = popNode(NodeKind.Identifier) ?: return null
        val assocTy = createWithChild(NodeKind.DependentAssociatedTypeRef, id) ?: return null
        if (proto != null) {
            assocTy.addChild(proto)
        }
        return assocTy
    }

    private fun isProtocolNode(node: Node): Boolean {
        if (node.kind != NodeKind.Type) return false
        if (node.numChildren == 0) return false
        val child = node.getFirstChild()
        return child.kind == NodeKind.Protocol ||
               child.kind == NodeKind.ProtocolSymbolicReference ||
               child.kind == NodeKind.ObjectiveCProtocolSymbolicReference
    }

    private fun demangleLayoutConstraint(): Node? {
        // Simplified layout constraint parsing
        when (nextChar()) {
            'U' -> return createNode(NodeKind.Identifier, "U")
            'R' -> return createNode(NodeKind.Identifier, "R")
            'N' -> return createNode(NodeKind.Identifier, "N")
            'C' -> return createNode(NodeKind.Identifier, "C")
            'D' -> return createNode(NodeKind.Identifier, "D")
            'T' -> return createNode(NodeKind.Identifier, "T")
            'E' -> {
                val size = demangleIndexAsNode() ?: return null
                val alignment = demangleIndexAsNode()
                return if (alignment != null) {
                    createWithChildren(NodeKind.Identifier, size, alignment)
                } else {
                    createWithChild(NodeKind.Identifier, size)
                }
            }
            'e' -> {
                val size = demangleIndexAsNode() ?: return null
                return createWithChild(NodeKind.Identifier, size)
            }
            'M' -> {
                val size = demangleIndexAsNode() ?: return null
                val alignment = demangleIndexAsNode()
                return if (alignment != null) {
                    createWithChildren(NodeKind.Identifier, size, alignment)
                } else {
                    createWithChild(NodeKind.Identifier, size)
                }
            }
            'm' -> {
                val size = demangleIndexAsNode() ?: return null
                return createWithChild(NodeKind.Identifier, size)
            }
            else -> return null
        }
    }

    // ===== Tuple =====

    private fun popTuple(): Node? {
        val root = createNode(NodeKind.Tuple)

        if (popNode(NodeKind.EmptyList) != null) {
            return createType(root)
        }

        var firstElem = false
        do {
            firstElem = popNode(NodeKind.FirstElementMarker) != null
            val element = createNode(NodeKind.TupleElement)

            // Check for variadic marker
            popNode(NodeKind.VariadicMarker)?.let { element.addChild(it) }

            // Check for label (Identifier becomes TupleElementName)
            popNode(NodeKind.Identifier)?.let { ident ->
                element.addChild(createNode(NodeKind.TupleElementName, ident.text))
            }

            val type = popNode(NodeKind.Type) ?: return null
            element.addChild(type)
            root.addChild(element)
        } while (!firstElem)

        root.reverseChildren()
        return createType(root)
    }

    // ===== Archetype =====

    private fun demangleArchetype(): Node? {
        return when (nextChar()) {
            'a' -> {
                // Associated type ref
                val ident = popNode(NodeKind.Identifier) ?: return null
                val archeTy = popTypeAndGetChild() ?: return null
                val assocTy = createType(createWithChildren(NodeKind.AssociatedTypeRef, archeTy, ident))
                if (assocTy != null) addSubstitution(assocTy)
                assocTy
            }
            'O' -> {
                // Opaque return type of (defining context)
                val definingContext = popContext() ?: return null
                createWithChild(NodeKind.OpaqueReturnTypeOf, definingContext)
            }
            'o' -> {
                // Opaque type with bound generics
                val index = demangleIndex()
                if (index < 0) return null
                // Simplified: skip bound generics for now
                val name = popNode() ?: return null
                val opaque = createWithChildren(NodeKind.OpaqueType, name, createNode(NodeKind.Index, index))
                val opaqueTy = createType(opaque)
                if (opaqueTy != null) addSubstitution(opaqueTy)
                opaqueTy
            }
            'r' -> {
                // Simple opaque return type
                createType(createNode(NodeKind.OpaqueReturnType))
            }
            'R' -> {
                // Opaque return type with index
                val ordinal = demangleIndex()
                if (ordinal < 0) return null
                createType(createWithChild(NodeKind.OpaqueReturnType,
                    createNode(NodeKind.OpaqueReturnTypeIndex, ordinal)))
            }
            'x' -> {
                // Associated type simple (with implicit first generic param)
                val t = demangleAssociatedTypeSimple(null)
                if (t != null) addSubstitution(t)
                t
            }
            'X' -> {
                // Associated type compound (with implicit first generic param)
                val t = demangleAssociatedTypeCompound(null)
                if (t != null) addSubstitution(t)
                t
            }
            'y' -> {
                // Associated type simple with generic param index
                val t = demangleAssociatedTypeSimple(demangleGenericParamIndex())
                if (t != null) addSubstitution(t)
                t
            }
            'Y' -> {
                // Associated type compound with generic param index
                val t = demangleAssociatedTypeCompound(demangleGenericParamIndex())
                if (t != null) addSubstitution(t)
                t
            }
            'z' -> {
                // Associated type simple with first generic param (0, 0)
                val t = demangleAssociatedTypeSimple(getDependentGenericParamType(0, 0))
                if (t != null) addSubstitution(t)
                t
            }
            'Z' -> {
                // Associated type compound with first generic param (0, 0)
                val t = demangleAssociatedTypeCompound(getDependentGenericParamType(0, 0))
                if (t != null) addSubstitution(t)
                t
            }
            'p' -> {
                // Opaque return type parent (mangled string)
                val name = demangleIdentifier() ?: return null
                createType(createWithChild(NodeKind.OpaqueReturnTypeParent, name))
            }
            else -> {
                pushBack()
                createType(demangleGenericParamIndex())
            }
        }
    }

    // ===== Protocol and Conformance =====

    private fun demangleProtocolListType(): Node? {
        val protoList = createNode(NodeKind.ProtocolList)
        val typeList = createNode(NodeKind.TypeList)

        // Pop protocols until we hit EmptyList/FirstElementMarker or run out
        while (true) {
            // EmptyList marks the end of the protocol list (empty list case)
            if (popNode(NodeKind.EmptyList) != null) break
            // FirstElementMarker separates protocols in a list
            if (popNode(NodeKind.FirstElementMarker) != null) continue
            val proto = popProtocol() ?: break
            typeList.addChild(proto)
        }

        protoList.addChild(typeList)

        return createType(protoList)
    }

    private fun popProtocolConformance(): Node? {
        return popNode(NodeKind.ProtocolConformance)
            ?: popNode(NodeKind.ConcreteProtocolConformance)
            ?: popNode(NodeKind.DependentProtocolConformanceRoot)
    }

    /**
     * Build a protocol conformance from elements on the stack.
     * Used when WP (protocol witness table) is encountered without an explicit conformance.
     * Stack should have: Module (conformance context), Type (protocol), Type (conforming type)
     */
    private fun buildProtocolConformance(): Node? {
        val module = popModule()
        val proto = popProtocol()  // Already returns Type-wrapped protocol
        val type = popNode(NodeKind.Type)
        if (type == null || proto == null) return null
        return createWithChildren(NodeKind.ProtocolConformance, type, proto, module)
    }

    private fun demangleConcreteProtocolConformance(): Node? {
        val conditionalConf = popAnyProtocolConformanceList()
        val type = popNode(NodeKind.Type)
        val proto = popProtocol()
        return createWithChildren(NodeKind.ConcreteProtocolConformance, type, proto, conditionalConf)
    }

    private fun demangleDependentProtocolConformanceRoot(): Node? {
        val index = demangleIndex()
        val proto = popProtocol()
        val type = popNode(NodeKind.Type)
        return createWithChildren(
            NodeKind.DependentProtocolConformanceRoot,
            type,
            proto,
            if (index >= 0) createNode(NodeKind.Index, index) else null
        )
    }

    private fun demangleDependentProtocolConformanceInherited(): Node? {
        val index = demangleIndex()
        val proto = popProtocol()
        val nested = popAnyProtocolConformance()
        return createWithChildren(
            NodeKind.DependentProtocolConformanceInherited,
            nested,
            proto,
            if (index >= 0) createNode(NodeKind.Index, index) else null
        )
    }

    private fun demangleDependentProtocolConformanceAssociated(): Node? {
        val index = demangleIndex()
        val assocType = popNode { isDeclName(it) }
        val nested = popAnyProtocolConformance()
        return createWithChildren(
            NodeKind.DependentProtocolConformanceAssociated,
            nested,
            assocType,
            if (index >= 0) createNode(NodeKind.Index, index) else null
        )
    }

    private fun popAnyProtocolConformance(): Node? {
        return popNode(NodeKind.ConcreteProtocolConformance)
            ?: popNode(NodeKind.DependentProtocolConformanceRoot)
            ?: popNode(NodeKind.DependentProtocolConformanceInherited)
            ?: popNode(NodeKind.DependentProtocolConformanceAssociated)
    }

    private fun popAnyProtocolConformanceList(): Node? {
        val list = createNode(NodeKind.AnyProtocolConformanceList)
        while (true) {
            val conf = popAnyProtocolConformance() ?: break
            list.addChild(conf)
        }
        list.reverseChildren()
        return list
    }

    private fun demangleRetroactiveConformance(): Node? {
        val idx = demangleIndex()
        if (idx < 0) return null
        val conf = popAnyProtocolConformance() ?: return null
        return createWithChildren(NodeKind.RetroactiveConformance, createNode(NodeKind.Index, idx), conf)
    }

    // ===== Builtin Types =====

    private fun demangleBuiltinType(): Node? {
        val maxTypeSize = 4096

        val ty: Node? = when (nextChar()) {
            'b' -> createNode(NodeKind.BuiltinTypeName, "Builtin.BridgeObject")
            'B' -> createNode(NodeKind.BuiltinTypeName, "Builtin.UnsafeValueBuffer")
            'e' -> createNode(NodeKind.BuiltinTypeName, "Builtin.Executor")
            'f' -> {
                val size = demangleIndex() - 1
                if (size <= 0 || size > maxTypeSize) return null
                createNode(NodeKind.BuiltinTypeName, "Builtin.FPIEEE$size")
            }
            'i' -> {
                val size = demangleIndex() - 1
                if (size <= 0 || size > maxTypeSize) return null
                createNode(NodeKind.BuiltinTypeName, "Builtin.Int$size")
            }
            'I' -> createNode(NodeKind.BuiltinTypeName, "Builtin.IntLiteral")
            'v' -> {
                val elts = demangleIndex() - 1
                if (elts <= 0 || elts > maxTypeSize) return null
                val eltType = popTypeAndGetChild() ?: return null
                if (eltType.kind != NodeKind.BuiltinTypeName) return null
                val eltName = eltType.text.removePrefix("Builtin.")
                createNode(NodeKind.BuiltinTypeName, "Builtin.Vec${elts}x$eltName")
            }
            'O' -> createNode(NodeKind.BuiltinTypeName, "Builtin.UnknownObject")
            'o' -> createNode(NodeKind.BuiltinTypeName, "Builtin.NativeObject")
            'p' -> createNode(NodeKind.BuiltinTypeName, "Builtin.RawPointer")
            'j' -> createNode(NodeKind.BuiltinTypeName, "Builtin.Job")
            'D' -> createNode(NodeKind.BuiltinTypeName, "Builtin.DefaultActorStorage")
            't' -> createNode(NodeKind.BuiltinTypeName, "Builtin.SILToken")
            'w' -> createNode(NodeKind.BuiltinTypeName, "Builtin.Word")
            'P' -> createNode(NodeKind.BuiltinTypeName, "Builtin.PackIndex")
            'T' -> createNode(NodeKind.BuiltinTupleType)
            else -> return null
        }

        return createType(ty)
    }

    // ===== Metatype =====

    private fun demangleMetatype(): Node? {
        return when (nextChar()) {
            'a' -> createWithPoppedType(NodeKind.TypeMetadataAccessFunction)
            'A' -> createWithChild(NodeKind.ReflectionMetadataAssocTypeDescriptor, popProtocolConformance())
            'b' -> createWithPoppedType(NodeKind.CanonicalSpecializedGenericTypeMetadataAccessFunction)
            'B' -> createWithChild(NodeKind.ReflectionMetadataBuiltinDescriptor, popNode(NodeKind.Type))
            'c' -> createWithChild(NodeKind.ProtocolConformanceDescriptor, popProtocolConformance())
            'C' -> {
                val ty = popNode(NodeKind.Type) ?: return null
                if (ty.numChildren == 0) return null
                val child = ty.getFirstChild()
                if (!isAnyGeneric(child.kind)) return null
                createWithChild(NodeKind.ReflectionMetadataSuperclassDescriptor, child)
            }
            'D' -> createWithPoppedType(NodeKind.TypeMetadataDemanglingCache)
            'f' -> createWithPoppedType(NodeKind.FullTypeMetadata)
            'F' -> createWithChild(NodeKind.ReflectionMetadataFieldDescriptor, popNode(NodeKind.Type))
            'g' -> createWithChild(NodeKind.OpaqueTypeDescriptorAccessor, popNode())
            'h' -> createWithChild(NodeKind.OpaqueTypeDescriptorAccessorImpl, popNode())
            'i' -> createWithPoppedType(NodeKind.TypeMetadataInstantiationFunction)
            'I' -> createWithPoppedType(NodeKind.TypeMetadataInstantiationCache)
            'j' -> createWithChild(NodeKind.OpaqueTypeDescriptorAccessorKey, popNode())
            'J' -> createWithChild(NodeKind.NoncanonicalSpecializedGenericTypeMetadataCache, popNode())
            'k' -> createWithChild(NodeKind.OpaqueTypeDescriptorAccessorVar, popNode())
            'K' -> createWithChild(NodeKind.MetadataInstantiationCache, popNode())
            'l' -> createWithPoppedType(NodeKind.TypeMetadataSingletonInitializationCache)
            'L' -> createWithPoppedType(NodeKind.TypeMetadataLazyCache)
            'm' -> createWithPoppedType(NodeKind.Metaclass)
            'M' -> createWithPoppedType(NodeKind.CanonicalSpecializedGenericMetaclass)
            'n' -> createWithPoppedType(NodeKind.NominalTypeDescriptor)
            'N' -> createWithPoppedType(NodeKind.NoncanonicalSpecializedGenericTypeMetadata)
            'o' -> createWithPoppedType(NodeKind.ClassMetadataBaseOffset)
            'p' -> createWithChild(NodeKind.ProtocolDescriptor, popProtocol())
            'P' -> createWithPoppedType(NodeKind.GenericTypeMetadataPattern)
            'q' -> createWithChild(NodeKind.Uniquable, popNode())
            'Q' -> createWithChild(NodeKind.OpaqueTypeDescriptor, popNode())
            'r' -> createWithPoppedType(NodeKind.TypeMetadataCompletionFunction)
            's' -> createWithPoppedType(NodeKind.ObjCResilientClassStub)
            'S' -> createWithChild(NodeKind.ProtocolSelfConformanceDescriptor, popProtocol())
            't' -> createWithPoppedType(NodeKind.FullObjCResilientClassStub)
            'u' -> createWithPoppedType(NodeKind.MethodLookupFunction)
            'U' -> createWithPoppedType(NodeKind.ObjCMetadataUpdateFunction)
            'V' -> createWithChild(NodeKind.PropertyDescriptor, popNode { isEntity(it) })
            'X' -> demanglePrivateContextDescriptor()
            'x' -> {
                val metatypeRepr = demangleMetatypeRepresentation() ?: return null
                val type = popNode(NodeKind.Type) ?: return null
                createWithChildren(NodeKind.Metatype, type, metatypeRepr)
            }
            'z' -> createWithPoppedType(NodeKind.CanonicalPrespecializedGenericTypeCachingOnceToken)
            else -> {
                pushBack()
                createWithPoppedType(NodeKind.Metatype)
            }
        }
    }

    private fun demanglePrivateContextDescriptor(): Node? {
        return when (nextChar()) {
            'E' -> {
                val extension = popContext() ?: return null
                createWithChild(NodeKind.ExtensionDescriptor, extension)
            }
            'M' -> {
                val module = popModule() ?: return null
                createWithChild(NodeKind.ModuleDescriptor, module)
            }
            'Y' -> {
                val discriminator = popNode(NodeKind.Identifier) ?: return null
                val context = popContext()
                val node = createNode(NodeKind.AnonymousDescriptor)
                if (context != null) node.addChild(context)
                node.addChild(discriminator)
                node
            }
            'X' -> {
                val context = popContext()
                val node = createNode(NodeKind.AnonymousDescriptor)
                if (context != null) node.addChild(context)
                node
            }
            'A' -> {
                val path = popAssocTypePath() ?: return null
                val base = popNode(NodeKind.Type) ?: return null
                createWithChildren(NodeKind.AssociatedTypeGenericParamRef, base, path)
            }
            else -> null
        }
    }

    private fun isAnyGeneric(kind: NodeKind): Boolean {
        return when (kind) {
            NodeKind.Class,
            NodeKind.Structure,
            NodeKind.Enum,
            NodeKind.Protocol,
            NodeKind.OtherNominalType,
            NodeKind.TypeAlias,
            NodeKind.TypeSymbolicReference,
            NodeKind.ProtocolSymbolicReference -> true
            else -> false
        }
    }

    private fun demangleMetatypeRepresentation(): Node? {
        return when (nextChar()) {
            't' -> createNode(NodeKind.MetatypeRepresentation, "thin")
            'T' -> createNode(NodeKind.MetatypeRepresentation, "thick")
            'o' -> createNode(NodeKind.MetatypeRepresentation, "ObjC")
            else -> {
                pushBack()
                null
            }
        }
    }

    private fun createWithPoppedType(kind: NodeKind): Node? {
        return createWithChild(kind, popNode(NodeKind.Type))
    }

    // ===== Local Identifier =====

    private fun demangleLocalIdentifier(): Node? {
        if (nextIf('L')) {
            val discriminator = popNode(NodeKind.Identifier)
            val name = popNode { isDeclName(it) }
            return createWithChildren(NodeKind.PrivateDeclName, discriminator, name)
        }
        if (nextIf('l')) {
            val discriminator = popNode(NodeKind.Identifier)
            return createWithChild(NodeKind.PrivateDeclName, discriminator)
        }
        if (peekChar()?.let { it in 'a'..'j' || it in 'A'..'J' } == true) {
            val relatedEntityKind = nextChar()
            val kindNd = createNode(NodeKind.Identifier, relatedEntityKind.toString())
            val name = popNode()
            val result = createNode(NodeKind.RelatedEntityDeclName)
            addChild(result, kindNd)
            return addChild(result, name)
        }
        val discriminator = demangleIndexAsNode()
        val name = popNode { isDeclName(it) }
        return createWithChildren(NodeKind.LocalDeclName, discriminator, name)
    }

    // ===== Function Entities =====

    // Argument types for demangleFunctionEntity
    private enum class FunctionEntityArgs { NONE, TYPE_AND_MAYBE_PRIVATE_NAME, TYPE_AND_INDEX, INDEX }

    private fun demangleFunctionEntity(): Node? {
        val (kind, args) = when (nextChar()) {
            'D' -> NodeKind.Deallocator to FunctionEntityArgs.NONE
            'd' -> NodeKind.Destructor to FunctionEntityArgs.NONE
            'Z' -> NodeKind.IsolatedDeallocator to FunctionEntityArgs.NONE
            'E' -> NodeKind.IVarDestroyer to FunctionEntityArgs.NONE
            'e' -> NodeKind.IVarInitializer to FunctionEntityArgs.NONE
            'i' -> NodeKind.Initializer to FunctionEntityArgs.NONE
            'a' -> {
                return demangleAccessor {
                    when (nextChar()) {
                        'O' -> NodeKind.OwningMutableAddressor
                        'o' -> NodeKind.NativeOwningMutableAddressor
                        'P' -> NodeKind.NativePinningMutableAddressor
                        'p' -> NodeKind.UnsafeMutableAddressor
                        else -> null
                    }
                }
            }
            'l' -> {
                return demangleAccessor {
                    when (nextChar()) {
                        'O' -> NodeKind.OwningAddressor
                        'o' -> NodeKind.NativeOwningAddressor
                        'P' -> NodeKind.NativePinningAddressor
                        'p' -> NodeKind.UnsafeAddressor
                        else -> null
                    }
                }
            }
            'g' -> return demangleAccessor { NodeKind.Getter }
            'G' -> return demangleAccessor { NodeKind.GlobalGetter }
            's' -> return demangleAccessor { NodeKind.Setter }
            'M' -> return demangleAccessor { NodeKind.ModifyAccessor }
            'r' -> return demangleAccessor { NodeKind.ReadAccessor }
            'm' -> return demangleAccessor { NodeKind.MaterializeForSet }
            'w' -> return demangleAccessor { NodeKind.WillSet }
            'W' -> return demangleAccessor { NodeKind.DidSet }
            'I' -> return demangleAccessor { NodeKind.InitAccessor }
            'A' -> NodeKind.DefaultArgumentInitializer to FunctionEntityArgs.INDEX
            'c' -> NodeKind.Constructor to FunctionEntityArgs.TYPE_AND_MAYBE_PRIVATE_NAME
            'C' -> NodeKind.Allocator to FunctionEntityArgs.TYPE_AND_MAYBE_PRIVATE_NAME
            'U' -> NodeKind.ExplicitClosure to FunctionEntityArgs.TYPE_AND_INDEX
            'u' -> NodeKind.ImplicitClosure to FunctionEntityArgs.TYPE_AND_INDEX
            'P' -> NodeKind.PropertyWrapperBackingInitializer to FunctionEntityArgs.NONE
            'F' -> NodeKind.PropertyWrappedFieldInitAccessor to FunctionEntityArgs.NONE
            else -> return null
        }

        var nameOrIndex: Node? = null
        var paramType: Node? = null
        var labelList: Node? = null

        when (args) {
            FunctionEntityArgs.NONE -> {}
            FunctionEntityArgs.TYPE_AND_MAYBE_PRIVATE_NAME -> {
                nameOrIndex = popNode(NodeKind.PrivateDeclName)
                paramType = popNode(NodeKind.Type)
                labelList = popFunctionParamLabels(paramType)
            }
            FunctionEntityArgs.TYPE_AND_INDEX -> {
                nameOrIndex = demangleIndexAsNode()
                paramType = popNode(NodeKind.Type)
            }
            FunctionEntityArgs.INDEX -> {
                nameOrIndex = demangleIndexAsNode()
            }
        }

        val ctx = popContext() ?: return null
        val entity = createWithChild(kind, ctx) ?: return null

        when (args) {
            FunctionEntityArgs.NONE -> {}
            FunctionEntityArgs.INDEX -> {
                if (nameOrIndex != null) entity.addChild(nameOrIndex)
            }
            FunctionEntityArgs.TYPE_AND_MAYBE_PRIVATE_NAME -> {
                if (labelList != null) entity.addChild(labelList)
                if (paramType != null) entity.addChild(paramType)
                if (nameOrIndex != null) entity.addChild(nameOrIndex)
            }
            FunctionEntityArgs.TYPE_AND_INDEX -> {
                if (nameOrIndex != null) entity.addChild(nameOrIndex)
                if (paramType != null) entity.addChild(paramType)
            }
        }

        return entity
    }

    private inline fun demangleAccessor(kindFn: () -> NodeKind?): Node? {
        val kind = kindFn() ?: return null
        val type = popNode(NodeKind.Type)
        val name = popNode { isDeclName(it) }
        val ctx = popContext()
        return createWithChildren(kind, ctx, name, type)
    }

    private fun demangleEntity(kind: NodeKind): Node? {
        val type = popNode(NodeKind.Type)
        val name = popNode { isDeclName(it) }
        val ctx = popContext()
        return createWithChildren(kind, ctx, name, type)
    }

    // ===== Variable =====

    private fun demangleVariable(): Node? {
        val type = popNode(NodeKind.Type) ?: return null
        val name = popNode { isDeclName(it) } ?: return null
        val ctx = popContext() ?: return null
        val variable = createWithChildren(NodeKind.Variable, ctx, name, type)
        // Now check for accessor suffix
        return demangleVariableAccessor(variable)
    }

    private fun demangleVariableAccessor(childNode: Node?): Node? {
        if (childNode == null) return null

        val kind = when (nextChar()) {
            'm' -> NodeKind.MaterializeForSet
            's' -> NodeKind.Setter
            'g' -> NodeKind.Getter
            'G' -> NodeKind.GlobalGetter
            'w' -> NodeKind.WillSet
            'W' -> NodeKind.DidSet
            'r' -> NodeKind.ReadAccessor
            'M' -> NodeKind.ModifyAccessor
            'i' -> NodeKind.InitAccessor
            'a' -> when (nextChar()) {
                'O' -> NodeKind.OwningMutableAddressor
                'o' -> NodeKind.NativeOwningMutableAddressor
                'P' -> NodeKind.NativePinningMutableAddressor
                'u' -> NodeKind.UnsafeMutableAddressor
                else -> return null
            }
            'l' -> when (nextChar()) {
                'O' -> NodeKind.OwningAddressor
                'o' -> NodeKind.NativeOwningAddressor
                'p' -> NodeKind.NativePinningAddressor
                'u' -> NodeKind.UnsafeAddressor
                else -> return null
            }
            'p' -> return childNode  // Pseudo-accessor referring to the variable itself
            else -> {
                pushBack()
                return childNode  // No accessor, return variable as-is
            }
        }

        return createWithChild(kind, childNode)
    }

    // ===== Subscript =====

    private fun demangleSubscript(): Node? {
        val labelList = popNode(NodeKind.LabelList)
        val type = popNode(NodeKind.Type)
        val name = popNode { isDeclName(it) }
        val ctx = popContext()

        val subscript = createWithChildren(NodeKind.Subscript, ctx, name)
        if (labelList != null) addChild(subscript, labelList)
        return addChild(subscript, type)
    }

    // ===== Impl Function Type =====

    private fun demangleImplFunctionType(): Node? {
        val funcType = createNode(NodeKind.ImplFunctionType)

        // Parse impl convention
        addChild(funcType, demangleImplConvention())

        // Parse function attributes
        if (nextIf('e')) funcType.addChild(createNode(NodeKind.ImplEscaping))
        if (nextIf('s')) funcType.addChild(createNode(NodeKind.ImplSendingResult))
        if (nextIf('E')) funcType.addChild(createNode(NodeKind.ImplErasedIsolation))

        // More attributes could follow - simplified for now
        while (peekChar()?.isLetter() == true && peekChar() != '_') {
            nextChar() // skip unknown attributes
        }

        // Parameters and results
        while (!nextIf('_')) {
            if (pos >= text.length) return null
            // Skip impl params - simplified
            nextChar()
        }

        return createType(funcType)
    }

    private fun demangleImplConvention(): Node? {
        return when (nextChar()) {
            't' -> createNode(NodeKind.ImplConvention, "thin")
            'T' -> createNode(NodeKind.ImplConvention, "thick")
            'c' -> createNode(NodeKind.ImplConvention, "c")
            'C' -> createNode(NodeKind.ImplConvention, "block")
            'm' -> createNode(NodeKind.ImplConvention, "method")
            'O' -> createNode(NodeKind.ImplConvention, "objc_method")
            'w' -> createNode(NodeKind.ImplConvention, "witness_method")
            else -> {
                pushBack()
                null
            }
        }
    }

    // ===== Differentiable Function Type =====

    private fun demangleDifferentiableFunctionType(): Node? {
        val kind = when (nextChar()) {
            'f' -> "forward"
            'r' -> "reverse"
            'd' -> "normal"
            'l' -> "linear"
            else -> return null
        }
        return createNode(NodeKind.DifferentiableFunctionType, kind)
    }

    // ===== Value Witness =====

    private fun demangleValueWitness(): Node? {
        val code = StringBuilder()
        code.append(nextChar())
        code.append(nextChar())

        val kind = ValueWitnessKind.fromMangling(code.toString()) ?: return null
        val type = popNode(NodeKind.Type) ?: return null

        return createWithChildren(
            NodeKind.ValueWitness,
            createNode(NodeKind.Index, kind.ordinal),
            type
        )
    }

    // ===== Witness =====

    private fun demangleWitness(): Node? {
        return when (nextChar()) {
            'V' -> createWithPoppedType(NodeKind.ValueWitnessTable)
            'v' -> {
                val directness = when (nextChar()) {
                    'd' -> NodeKind.Directness to "direct"
                    'i' -> NodeKind.Directness to "indirect"
                    else -> return null
                }
                val type = popNode(NodeKind.Type) ?: return null
                createWithChildren(
                    NodeKind.FieldOffset,
                    createNode(directness.first, directness.second),
                    type
                )
            }
            'C' -> {
                // Enum case
                val entity = popNode { isEntity(it) } ?: return null
                createWithChild(NodeKind.EnumCase, entity)
            }
            'P' -> {
                val conformance = popProtocolConformance() ?: buildProtocolConformance()
                createWithChild(NodeKind.ProtocolWitnessTable, conformance)
            }
            'G' -> {
                val conformance = popProtocolConformance() ?: buildProtocolConformance()
                createWithChild(NodeKind.GenericProtocolWitnessTable, conformance)
            }
            'I' -> {
                val conformance = popProtocolConformance() ?: buildProtocolConformance()
                createWithChild(NodeKind.GenericProtocolWitnessTableInstantiationFunction, conformance)
            }
            'l' -> {
                val type = popNode(NodeKind.Type) ?: return null
                val conformance = popProtocolConformance() ?: buildProtocolConformance() ?: return null
                createWithChildren(NodeKind.LazyProtocolWitnessTableAccessor, type, conformance)
            }
            'L' -> {
                val type = popNode(NodeKind.Type) ?: return null
                val conformance = popProtocolConformance() ?: buildProtocolConformance() ?: return null
                createWithChildren(NodeKind.LazyProtocolWitnessTableCacheVariable, type, conformance)
            }
            'a' -> {
                val conformance = popProtocolConformance() ?: buildProtocolConformance()
                createWithChild(NodeKind.ProtocolWitnessTableAccessor, conformance)
            }
            't' -> {
                val conf = popProtocolConformance() ?: return null
                val name = popNode { isDeclName(it) } ?: return null
                createWithChildren(NodeKind.AssociatedTypeMetadataAccessor, name, conf)
            }
            'T' -> {
                val conf = popProtocolConformance() ?: return null
                val name = popNode { isDeclName(it) } ?: return null
                createWithChildren(NodeKind.AssociatedTypeWitnessTableAccessor, name, conf)
            }
            'b' -> {
                val conf = popProtocolConformance() ?: return null
                val proto = popProtocol() ?: return null
                createWithChildren(NodeKind.BaseWitnessTableAccessor, proto, conf)
            }
            'O' -> {
                return when (nextChar()) {
                    'y' -> createWithPoppedType(NodeKind.OutlinedCopy)
                    'e' -> createWithPoppedType(NodeKind.OutlinedConsume)
                    'r' -> createWithPoppedType(NodeKind.OutlinedRetain)
                    's' -> createWithPoppedType(NodeKind.OutlinedRelease)
                    'b' -> createWithPoppedType(NodeKind.OutlinedInitializeWithTake)
                    'c' -> createWithPoppedType(NodeKind.OutlinedInitializeWithCopy)
                    'd' -> createWithPoppedType(NodeKind.OutlinedAssignWithTake)
                    'f' -> createWithPoppedType(NodeKind.OutlinedAssignWithCopy)
                    'h' -> createWithPoppedType(NodeKind.OutlinedDestroy)
                    else -> null
                }
            }
            else -> {
                pushBack()
                null
            }
        }
    }

    // ===== Special Types =====

    private fun demangleSpecialType(): Node? {
        return when (nextChar()) {
            'f' -> popFunctionType(NodeKind.ThinFunctionType)
            'F' -> {
                val convNode = popNode(NodeKind.ClangType)
                popFunctionType(NodeKind.CFunctionPointer, hasClangType = convNode != null)
            }
            'o' -> createType(createWithChild(NodeKind.Unowned, popTypeAndGetChild()))
            'u' -> createType(createWithChild(NodeKind.Unmanaged, popTypeAndGetChild()))
            'w' -> createType(createWithChild(NodeKind.Weak, popTypeAndGetChild()))
            'b' -> createType(createWithChild(NodeKind.SILBoxType, popNode(NodeKind.Type)))
            'D' -> createType(createNode(NodeKind.DynamicSelf))
            'M' -> {
                val metatypeRepr = demangleMetatypeRepresentation() ?: return null
                val type = popNode(NodeKind.Type) ?: return null
                createType(createWithChildren(NodeKind.Metatype, type, metatypeRepr))
            }
            'm' -> {
                val metatypeRepr = demangleMetatypeRepresentation() ?: return null
                val type = popNode(NodeKind.Type) ?: return null
                createType(createWithChildren(NodeKind.ExistentialMetatype, type, metatypeRepr))
            }
            'p' -> createType(createWithChild(NodeKind.ExistentialMetatype, popNode(NodeKind.Type)))
            'c' -> popFunctionType(NodeKind.NoEscapeFunctionType)
            'B' -> {
                // Objc block
                popFunctionType(NodeKind.ObjCBlock)
            }
            'e' -> popFunctionType(NodeKind.EscapingObjCBlock)
            'C' -> {
                // C function pointer with convention
                popFunctionType(NodeKind.CFunctionPointer)
            }
            'E' -> createType(createNode(NodeKind.ErrorType))
            'S' -> demangleConstrainedExistential()
            'A' -> {
                // AutoClosureType or EscapingAutoClosureType
                if (nextIf('E')) {
                    popFunctionType(NodeKind.EscapingAutoClosureType)
                } else {
                    popFunctionType(NodeKind.AutoClosureType)
                }
            }
            else -> {
                pushBack()
                null
            }
        }
    }

    private fun demangleConstrainedExistential(): Node? {
        val reqs = popNode(NodeKind.ConstrainedExistentialRequirementList)
        val type = popNode(NodeKind.Type) ?: return null
        return createType(createWithChildren(NodeKind.ConstrainedExistential, type, reqs))
    }

    // ===== Thunks and Specializations =====

    private fun demangleThunkOrSpecialization(): Node? {
        return when (nextChar()) {
            'c' -> createWithChild(NodeKind.CurryThunk, popNode { isEntity(it) })
            'j' -> createWithChild(NodeKind.DispatchThunk, popNode { isEntity(it) })
            'q' -> createWithChild(NodeKind.MethodDescriptor, popNode { isEntity(it) })
            'o' -> createNode(NodeKind.ObjCAttribute)
            'O' -> createNode(NodeKind.NonObjCAttribute)
            'D' -> createNode(NodeKind.DynamicAttribute)
            'd' -> createNode(NodeKind.DirectMethodReferenceAttribute)
            'a' -> createNode(NodeKind.PartialApplyObjCForwarder)
            'A' -> createNode(NodeKind.PartialApplyForwarder)
            'm' -> createNode(NodeKind.MergedFunction)
            'X' -> createNode(NodeKind.DynamicallyReplaceableFunctionKey)
            'x' -> createNode(NodeKind.DynamicallyReplaceableFunctionImpl)
            'I' -> createNode(NodeKind.DynamicallyReplaceableFunctionVar)
            'u' -> createNode(NodeKind.AsyncFunctionPointer)
            'n' -> {
                // Associated conformance descriptor
                val proto = popProtocol()
                val assocTypePath = popAssocTypePath()
                val type = popNode(NodeKind.Type)
                createWithChildren(NodeKind.AssociatedConformanceDescriptor, type, assocTypePath, proto)
            }
            'N' -> {
                // Default associated conformance accessor
                val proto = popProtocol()
                val assocTypePath = popAssocTypePath()
                val type = popNode(NodeKind.Type)
                createWithChildren(NodeKind.DefaultAssociatedConformanceAccessor, type, assocTypePath, proto)
            }
            'b' -> {
                // Base conformance descriptor
                val proto = popProtocol()
                val type = popNode(NodeKind.Type)
                createWithChildren(NodeKind.BaseConformanceDescriptor, type, proto)
            }
            'l' -> {
                // Associated type descriptor
                val assocTypeName = popAssocTypeName() ?: return null
                createWithChild(NodeKind.AssociatedTypeDescriptor, assocTypeName)
            }
            'V' -> {
                val base = popNode { isEntity(it) } ?: return null
                val derived = popNode { isEntity(it) } ?: return null
                createWithChildren(NodeKind.VTableThunk, derived, base)
            }
            'W' -> {
                val entity = popNode { isEntity(it) } ?: return null
                val conf = popProtocolConformance() ?: return null
                createWithChildren(NodeKind.ProtocolWitness, conf, entity)
            }
            'R' -> createNode(NodeKind.ReabstractionThunkHelper)
            'r' -> createNode(NodeKind.ReabstractionThunk)
            'g' -> demangleGenericSpecialization(NodeKind.GenericSpecialization)
            'G' -> demangleGenericSpecialization(NodeKind.GenericSpecializationNotReAbstracted)
            's' -> demangleGenericSpecialization(NodeKind.GenericSpecializationInResilienceDomain)
            'p' -> demangleGenericSpecialization(NodeKind.GenericPartialSpecialization)
            'P' -> demangleGenericSpecialization(NodeKind.GenericPartialSpecializationNotReAbstracted)
            'f' -> demangleFunctionSpecialization()
            'h' -> {
                val type = popNode(NodeKind.Type) ?: return null
                createWithChild(NodeKind.KeyPathGetterThunkHelper, type)
            }
            'k' -> {
                val type = popNode(NodeKind.Type) ?: return null
                createWithChild(NodeKind.KeyPathSetterThunkHelper, type)
            }
            'L' -> {
                val type = popNode(NodeKind.Type) ?: return null
                // Check if this is a protocol type - then it's ProtocolRequirementsBaseDescriptor
                val child = if (type.numChildren > 0) type.getFirstChild() else null
                if (child?.kind == NodeKind.Protocol || child?.kind == NodeKind.ProtocolSymbolicReference) {
                    createWithChild(NodeKind.ProtocolRequirementsBaseDescriptor, type)
                } else {
                    createWithChild(NodeKind.KeyPathEqualsThunkHelper, type)
                }
            }
            'H' -> {
                val type = popNode(NodeKind.Type) ?: return null
                createWithChild(NodeKind.KeyPathHashThunkHelper, type)
            }
            'E' -> createNode(NodeKind.DistributedThunk)
            'F' -> createNode(NodeKind.DistributedAccessor)
            'S' -> createWithChild(NodeKind.ProtocolSelfConformanceWitness, popNode { isEntity(it) })
            'C' -> {
                // Coroutine function pointer
                createWithChild(NodeKind.CoroFunctionPointer, popNode())
            }
            'Y' -> {
                // Async suspend resume partial function
                val discriminator = demangleIndexAsNode() ?: return null
                createWithChild(NodeKind.AsyncSuspendResumePartialFunction, discriminator)
            }
            'Q' -> {
                // Async await resume partial function
                val discriminator = demangleIndexAsNode() ?: return null
                createWithChild(NodeKind.AsyncAwaitResumePartialFunction, discriminator)
            }
            else -> {
                pushBack()
                null
            }
        }
    }

    private fun popAssocTypePath(): Node? {
        val path = createNode(NodeKind.AssocTypePath)
        while (true) {
            val ref = popAssociatedTypeRef() ?: break
            path.addChild(ref)
        }
        path.reverseChildren()
        return if (path.numChildren > 0) path else null
    }

    private fun popAssociatedTypeRef(): Node? {
        val name = popNode { isDeclName(it) }
        val proto = popNode(NodeKind.Type)
        if (name != null && proto != null) {
            return createWithChildren(NodeKind.DependentAssociatedTypeRef, name, proto)
        } else if (name != null) {
            return createWithChild(NodeKind.DependentAssociatedTypeRef, name)
        }
        return null
    }

    private fun demangleGenericSpecialization(kind: NodeKind): Node? {
        val spec = createNode(kind)

        // Parse pass ID and other metadata
        // Need to actually consume input chars, not just pop from stack
        while (!nextIf('_')) {
            if (pos >= text.length) return null
            // Skip the specialization encoding for now - simplified implementation
            nextChar()
        }

        // Add the specialized function
        while (true) {
            val child = popNode() ?: break
            spec.addChild(child)
        }
        spec.reverseChildren()

        return spec
    }

    private fun demangleGenericSpecializationParam(): Node? {
        val param = createNode(NodeKind.GenericSpecializationParam)
        while (true) {
            val type = popNode(NodeKind.Type) ?: break
            param.addChild(type)
        }
        param.reverseChildren()
        return param
    }

    private fun demangleFunctionSpecialization(): Node? {
        // Simplified function specialization parsing
        val spec = createNode(NodeKind.FunctionSignatureSpecialization)

        while (!nextIf('_')) {
            if (pos >= text.length) return null
            nextChar() // Skip specialization params for now
        }

        while (true) {
            val child = popNode() ?: break
            spec.addChild(child)
        }
        spec.reverseChildren()

        return spec
    }

    // ===== Predicate Functions =====

    companion object {
        const val STDLIB_NAME = "Swift"
        const val MANGLING_MODULE_OBJC = "__C"
        const val MANGLING_MODULE_CLANG_IMPORTER = "__C_Synthesized"
        const val MAX_NUM_WORDS = 26
        const val MAX_REPEAT_COUNT = 2048

        fun isDeclName(kind: NodeKind): Boolean = when (kind) {
            NodeKind.Identifier,
            NodeKind.LocalDeclName,
            NodeKind.PrivateDeclName,
            NodeKind.RelatedEntityDeclName,
            NodeKind.PrefixOperator,
            NodeKind.PostfixOperator,
            NodeKind.InfixOperator,
            NodeKind.TypeSymbolicReference,
            NodeKind.ProtocolSymbolicReference,
            NodeKind.ObjectiveCProtocolSymbolicReference -> true
            else -> false
        }

        fun isAnyGeneric(kind: NodeKind): Boolean = when (kind) {
            NodeKind.Structure,
            NodeKind.Class,
            NodeKind.Enum,
            NodeKind.Protocol,
            NodeKind.ProtocolSymbolicReference,
            NodeKind.ObjectiveCProtocolSymbolicReference,
            NodeKind.OtherNominalType,
            NodeKind.TypeAlias,
            NodeKind.TypeSymbolicReference,
            NodeKind.BuiltinTupleType -> true
            else -> false
        }

        fun isNominalType(kind: NodeKind): Boolean = when (kind) {
            NodeKind.Structure,
            NodeKind.Class,
            NodeKind.Enum,
            NodeKind.Protocol,
            NodeKind.OtherNominalType,
            NodeKind.TypeAlias -> true
            else -> false
        }

        fun isEntity(kind: NodeKind): Boolean {
            if (kind == NodeKind.Type) return true
            return NodeKind.isContext(kind)
        }

        fun isRequirement(kind: NodeKind): Boolean = when (kind) {
            NodeKind.DependentGenericParamPackMarker,
            NodeKind.DependentGenericParamValueMarker,
            NodeKind.DependentGenericSameTypeRequirement,
            NodeKind.DependentGenericSameShapeRequirement,
            NodeKind.DependentGenericLayoutRequirement,
            NodeKind.DependentGenericConformanceRequirement,
            NodeKind.DependentGenericInverseConformanceRequirement -> true
            else -> false
        }

        fun isFunctionAttr(kind: NodeKind): Boolean = when (kind) {
            NodeKind.FunctionSignatureSpecialization,
            NodeKind.GenericSpecialization,
            NodeKind.GenericSpecializationPrespecialized,
            NodeKind.InlinedGenericFunction,
            NodeKind.GenericSpecializationNotReAbstracted,
            NodeKind.GenericPartialSpecialization,
            NodeKind.GenericPartialSpecializationNotReAbstracted,
            NodeKind.GenericSpecializationInResilienceDomain,
            NodeKind.ObjCAttribute,
            NodeKind.NonObjCAttribute,
            NodeKind.DynamicAttribute,
            NodeKind.DirectMethodReferenceAttribute,
            NodeKind.VTableAttribute,
            NodeKind.PartialApplyForwarder,
            NodeKind.PartialApplyObjCForwarder,
            NodeKind.OutlinedVariable,
            NodeKind.OutlinedReadOnlyObject,
            NodeKind.OutlinedBridgedMethod,
            NodeKind.MergedFunction,
            NodeKind.DistributedThunk,
            NodeKind.DistributedAccessor,
            NodeKind.DynamicallyReplaceableFunctionImpl,
            NodeKind.DynamicallyReplaceableFunctionKey,
            NodeKind.DynamicallyReplaceableFunctionVar,
            NodeKind.AsyncFunctionPointer,
            NodeKind.AsyncAwaitResumePartialFunction,
            NodeKind.AsyncSuspendResumePartialFunction,
            NodeKind.AccessibleFunctionRecord,
            NodeKind.BackDeploymentThunk,
            NodeKind.BackDeploymentFallback,
            NodeKind.HasSymbolQuery,
            NodeKind.CoroFunctionPointer,
            NodeKind.DefaultOverride -> true
            else -> false
        }
    }
}

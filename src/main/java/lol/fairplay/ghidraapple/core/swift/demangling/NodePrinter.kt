package lol.fairplay.ghidraapple.core.swift.demangling

/**
 * Converts a demangled Swift AST back to human-readable form.
 *
 * This printer walks the AST produced by the Demangler and generates
 * a string representation that resembles Swift source syntax.
 */
class NodePrinter(
    private val options: DemangleOptions = DemangleOptions()
) {
    private val output = StringBuilder()
    private var isValid = true

    companion object {
        private const val MAX_DEPTH = 768
        private const val STDLIB_NAME = "Swift"
        private const val OBJC_MODULE = "__C"
        private const val LLDB_EXPR_PREFIX = "__lldb_expr_"

        /**
         * Generate a generic parameter name like "A", "B", ..., "A1", etc.
         */
        fun genericParameterName(depth: Long, index: Long): String {
            val sb = StringBuilder()
            var idx = index
            do {
                sb.append(('A'.code + (idx % 26).toInt()).toChar())
                idx /= 26
            } while (idx > 0)
            if (depth != 0L) {
                sb.append(depth)
            }
            return sb.toString()
        }
    }

    /**
     * Print the root node and return the result string.
     */
    fun print(root: Node?): String {
        if (root == null) return ""
        output.clear()
        isValid = true
        printNode(root, 0)
        return if (isValid) output.toString() else ""
    }

    private fun setInvalid() {
        isValid = false
    }

    // ===== Main Print Dispatch =====

    private fun printNode(node: Node?, depth: Int, asPrefixContext: Boolean = false): Node? {
        if (depth > MAX_DEPTH) {
            output.append("<<too complex>>")
            return null
        }

        if (node == null) {
            output.append("<null>")
            return null
        }

        return when (node.kind) {
            // ===== Top-Level =====
            NodeKind.Global -> {
                printChildren(node, depth)
                null
            }

            // ===== Simple Nodes =====
            NodeKind.Identifier -> {
                output.append(node.text)
                null
            }

            NodeKind.Number -> {
                output.append(node.index)
                null
            }

            NodeKind.Index -> {
                output.append(node.index)
                null
            }

            NodeKind.Module -> {
                if (shouldPrintModule(node.text)) {
                    output.append(node.text)
                }
                null
            }

            NodeKind.Suffix -> {
                output.append(" with unmangled suffix \"")
                output.append(node.text.replace("\"", "\\\""))
                output.append("\"")
                null
            }

            // ===== Type Wrappers =====
            NodeKind.Type -> {
                printNode(node.getFirstChild(), depth + 1)
            }

            NodeKind.TypeMangling -> {
                printNode(node.getFirstChild(), depth + 1)
            }

            // ===== Static =====
            NodeKind.Static -> {
                output.append("static ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Nominal Types =====
            NodeKind.Class,
            NodeKind.Structure,
            NodeKind.Enum,
            NodeKind.Protocol,
            NodeKind.TypeAlias,
            NodeKind.OtherNominalType -> {
                printNominalType(node, depth, asPrefixContext)
            }

            // ===== Bound Generic Types =====
            NodeKind.BoundGenericClass,
            NodeKind.BoundGenericStructure,
            NodeKind.BoundGenericEnum,
            NodeKind.BoundGenericProtocol,
            NodeKind.BoundGenericTypeAlias,
            NodeKind.BoundGenericOtherNominalType -> {
                printBoundGenericType(node, depth)
            }

            // ===== Functions =====
            NodeKind.Function,
            NodeKind.BoundGenericFunction -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = true)
            }

            NodeKind.Subscript -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = false, overwriteName = "subscript")
            }

            // ===== Accessors =====
            NodeKind.Getter -> printAccessor(node, depth, "getter")
            NodeKind.Setter -> printAccessor(node, depth, "setter")
            NodeKind.WillSet -> printAccessor(node, depth, "willSet")
            NodeKind.DidSet -> printAccessor(node, depth, "didSet")
            NodeKind.ReadAccessor -> printAccessor(node, depth, "read")
            NodeKind.ModifyAccessor -> printAccessor(node, depth, "modify")
            NodeKind.MaterializeForSet -> printAccessor(node, depth, "materializeForSet")
            NodeKind.GlobalGetter -> printAccessor(node, depth, "globalGetter")
            NodeKind.UnsafeAddressor -> printAccessor(node, depth, "unsafeAddressor")
            NodeKind.UnsafeMutableAddressor -> printAccessor(node, depth, "unsafeMutableAddressor")
            NodeKind.OwningAddressor -> printAccessor(node, depth, "owningAddressor")
            NodeKind.OwningMutableAddressor -> printAccessor(node, depth, "owningMutableAddressor")
            NodeKind.NativeOwningAddressor -> printAccessor(node, depth, "nativeOwningAddressor")
            NodeKind.NativeOwningMutableAddressor -> printAccessor(node, depth, "nativeOwningMutableAddressor")
            NodeKind.NativePinningAddressor -> printAccessor(node, depth, "nativePinningAddressor")
            NodeKind.NativePinningMutableAddressor -> printAccessor(node, depth, "nativePinningMutableAddressor")
            NodeKind.InitAccessor -> printAccessor(node, depth, "init")

            // ===== Variables =====
            NodeKind.Variable -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.WithColon, hasName = true)
            }

            // ===== Constructors/Destructors =====
            NodeKind.Allocator -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = false, overwriteName = "__allocating_init")
            }
            NodeKind.Constructor -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = false, overwriteName = "init")
            }
            NodeKind.Deallocator -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.NoType, hasName = false, overwriteName = "__deallocating_deinit")
            }
            NodeKind.Destructor -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.NoType, hasName = false, overwriteName = "deinit")
            }
            NodeKind.IVarInitializer -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.NoType, hasName = false, overwriteName = "__ivar_initializer")
            }
            NodeKind.IVarDestroyer -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.NoType, hasName = false, overwriteName = "__ivar_destroyer")
            }

            // ===== Function Types =====
            NodeKind.FunctionType,
            NodeKind.NoEscapeFunctionType,
            NodeKind.AutoClosureType,
            NodeKind.EscapingAutoClosureType,
            NodeKind.ThinFunctionType,
            NodeKind.CFunctionPointer,
            NodeKind.ObjCBlock,
            NodeKind.EscapingObjCBlock,
            NodeKind.UncurriedFunctionType -> {
                printFunctionType(null, node, depth)
                null
            }

            // ===== Argument/Return Types =====
            NodeKind.ArgumentTuple -> {
                printFunctionParams(node, depth)
                null
            }

            NodeKind.ReturnType -> {
                if (node.numChildren > 0) {
                    printNode(node.getFirstChild(), depth + 1)
                }
                null
            }

            // ===== Tuple Types =====
            NodeKind.Tuple -> {
                output.append("(")
                printChildren(node, depth, separator = ", ")
                output.append(")")
                null
            }

            NodeKind.TupleElement -> {
                val label = node.children.find { it.kind == NodeKind.TupleElementName }
                val type = node.children.find { it.kind == NodeKind.Type }
                if (label != null) {
                    output.append(label.text)
                    output.append(": ")
                }
                if (type != null) {
                    printNode(type, depth + 1)
                }
                null
            }

            NodeKind.TupleElementName -> {
                output.append(node.text)
                null
            }

            // ===== Generic Types =====
            NodeKind.DependentGenericType -> {
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.DependentGenericParamType -> {
                val depthVal = node.children.getOrNull(0)?.index ?: 0
                val indexVal = node.children.getOrNull(1)?.index ?: 0
                output.append("τ_")
                output.append(depthVal)
                output.append("_")
                output.append(indexVal)
                null
            }

            NodeKind.DependentGenericSignature -> {
                printGenericSignature(node, depth)
                null
            }

            NodeKind.DependentGenericParamCount -> {
                null // Handled by printGenericSignature
            }

            // ===== Generic Constraints =====
            NodeKind.DependentGenericConformanceRequirement -> {
                // param : Protocol
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(": ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.DependentGenericSameTypeRequirement -> {
                // param == type
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(" == ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.DependentGenericLayoutRequirement -> {
                // param : layout
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(": ")
                val layout = node.children.getOrNull(1)
                if (layout?.hasText == true) {
                    when (layout.text) {
                        "C" -> output.append("AnyObject")
                        "D" -> output.append("NativeClass")
                        "R" -> output.append("RefCountedObject")
                        "N" -> output.append("NativeRefCountedObject")
                        "T" -> output.append("Trivial")
                        "U" -> output.append("Unknown")
                        "E" -> {
                            output.append("Trivial<")
                            printNode(node.children.getOrNull(2), depth + 1)
                            output.append(">")
                        }
                        "e" -> {
                            output.append("TrivialAtMost<")
                            printNode(node.children.getOrNull(2), depth + 1)
                            output.append(">")
                        }
                        "M" -> {
                            output.append("TrivialStride<")
                            printNode(node.children.getOrNull(2), depth + 1)
                            output.append(">")
                        }
                        "m" -> {
                            output.append("TrivialStrideAtMost<")
                            printNode(node.children.getOrNull(2), depth + 1)
                            output.append(">")
                        }
                        else -> output.append(layout.text)
                    }
                } else {
                    output.append("_Layout")
                }
                null
            }

            NodeKind.DependentMemberType -> {
                // base.member
                val base = node.children.getOrNull(0)
                val member = node.children.getOrNull(1)
                printNode(base, depth + 1)
                output.append(".")
                if (member?.kind == NodeKind.DependentAssociatedTypeRef) {
                    printNode(member.children.getOrNull(0), depth + 1)
                } else {
                    printNode(member, depth + 1)
                }
                null
            }

            // ===== Type List =====
            NodeKind.TypeList -> {
                printChildren(node, depth, separator = ", ")
                null
            }

            NodeKind.EmptyList -> {
                // Nothing to print
                null
            }

            // ===== Metatypes =====
            NodeKind.Metatype -> {
                printNode(node.getFirstChild(), depth + 1)
                output.append(".Type")
                null
            }

            NodeKind.ExistentialMetatype -> {
                printNode(node.getFirstChild(), depth + 1)
                output.append(".Protocol")
                null
            }

            NodeKind.MetatypeRepresentation -> {
                output.append(node.text)
                null
            }

            // ===== Special Types =====
            NodeKind.InOut -> {
                output.append("inout ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Shared -> {
                output.append("__shared ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Owned -> {
                output.append("__owned ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Isolated -> {
                output.append("isolated ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Sending -> {
                output.append("sending ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.NoDerivative -> {
                output.append("@noDerivative ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.VariadicMarker -> {
                output.append("...")
                null
            }

            // ===== Builtin Types =====
            NodeKind.BuiltinTypeName -> {
                output.append(node.text)
                null
            }

            // ===== Protocol Types =====
            NodeKind.ProtocolList -> {
                val typeList = node.getFirstChild()
                if (typeList.numChildren == 0) {
                    output.append("Any")
                } else {
                    printChildren(typeList, depth, separator = " & ")
                }
                null
            }

            NodeKind.ProtocolListWithAnyObject -> {
                val protocols = node.getFirstChild()
                if (protocols.getFirstChild().numChildren == 0) {
                    output.append("AnyObject")
                } else {
                    printNode(protocols, depth + 1)
                    output.append(" & AnyObject")
                }
                null
            }

            NodeKind.ProtocolListWithClass -> {
                printNode(node.children.getOrNull(1), depth + 1)
                output.append(" & ")
                printNode(node.children.getOrNull(0), depth + 1)
                null
            }

            // ===== Extensions =====
            NodeKind.Extension -> {
                printExtension(node, depth, asPrefixContext)
            }

            // ===== Annotations =====
            NodeKind.ThrowsAnnotation -> {
                output.append(" throws")
                null
            }

            NodeKind.TypedThrowsAnnotation -> {
                output.append(" throws(")
                printNode(node.getFirstChild(), depth + 1)
                output.append(")")
                null
            }

            NodeKind.AsyncAnnotation -> {
                output.append(" async")
                null
            }

            NodeKind.ConcurrentFunctionType -> {
                output.append("@Sendable ")
                null
            }

            NodeKind.GlobalActorFunctionType -> {
                output.append("@")
                printNode(node.getFirstChild(), depth + 1)
                output.append(" ")
                null
            }

            NodeKind.DifferentiableFunctionType -> {
                output.append("@differentiable")
                if (node.numChildren > 0) {
                    output.append("(")
                    printNode(node.getFirstChild(), depth + 1)
                    output.append(")")
                }
                output.append(" ")
                null
            }

            // ===== Local/Private Names =====
            NodeKind.LocalDeclName -> {
                printNode(node.children.getOrNull(1), depth + 1)
                output.append(" #")
                printNode(node.children.getOrNull(0), depth + 1)
                null
            }

            NodeKind.PrivateDeclName -> {
                if (node.numChildren > 1) {
                    if (options.showPrivateDiscriminators) {
                        output.append("(")
                        printNode(node.children.getOrNull(0), depth + 1)
                        output.append(")")
                    }
                    printNode(node.children.getOrNull(1), depth + 1)
                } else {
                    if (options.showPrivateDiscriminators) {
                        output.append("(")
                        printNode(node.children.getOrNull(0), depth + 1)
                        output.append(")")
                    }
                }
                null
            }

            NodeKind.RelatedEntityDeclName -> {
                output.append("related decl '")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append("' for ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            // ===== Metadata =====
            NodeKind.TypeMetadata -> {
                output.append("type metadata for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataAccessFunction -> {
                output.append("type metadata accessor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataInstantiationFunction -> {
                output.append("type metadata instantiation function for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataLazyCache -> {
                output.append("lazy cache variable for type metadata for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Metaclass -> {
                output.append("metaclass for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.FullTypeMetadata -> {
                output.append("full type metadata for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.NominalTypeDescriptor -> {
                output.append("nominal type descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataInstantiationCache -> {
                output.append("type metadata instantiation cache for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataSingletonInitializationCache -> {
                output.append("type metadata singleton initialization cache for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataDemanglingCache -> {
                output.append("type metadata demangling cache for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.TypeMetadataCompletionFunction -> {
                output.append("type metadata completion function for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.CanonicalSpecializedGenericMetaclass -> {
                output.append("canonical specialized generic metaclass for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.CanonicalSpecializedGenericTypeMetadataAccessFunction -> {
                output.append("canonical specialized generic type metadata accessor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.NoncanonicalSpecializedGenericTypeMetadata -> {
                output.append("noncanonical specialized generic type metadata for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.NoncanonicalSpecializedGenericTypeMetadataCache -> {
                output.append("noncanonical specialized generic type metadata cache for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.MetadataInstantiationCache -> {
                output.append("metadata instantiation cache for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ClassMetadataBaseOffset -> {
                output.append("class metadata base offset for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.GenericTypeMetadataPattern -> {
                output.append("generic type metadata pattern for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.MethodLookupFunction -> {
                output.append("method lookup function for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ObjCMetadataUpdateFunction -> {
                output.append("ObjC metadata update function for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ObjCResilientClassStub -> {
                output.append("ObjC resilient class stub for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.FullObjCResilientClassStub -> {
                output.append("full ObjC resilient class stub for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.CanonicalPrespecializedGenericTypeCachingOnceToken -> {
                output.append("canonical prespecialized generic type caching once token for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Descriptors =====
            NodeKind.PropertyDescriptor -> {
                output.append("property descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ModuleDescriptor -> {
                output.append("module descriptor ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ExtensionDescriptor -> {
                output.append("extension descriptor ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.AnonymousDescriptor -> {
                output.append("anonymous descriptor ")
                for (child in node.children) {
                    printNode(child, depth + 1)
                }
                null
            }

            NodeKind.ProtocolSelfConformanceDescriptor -> {
                output.append("protocol self-conformance descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Opaque Type =====
            NodeKind.OpaqueTypeDescriptor -> {
                output.append("opaque type descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.OpaqueTypeDescriptorAccessor -> {
                output.append("opaque type descriptor accessor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.OpaqueTypeDescriptorAccessorImpl -> {
                output.append("opaque type descriptor accessor impl for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.OpaqueTypeDescriptorAccessorKey -> {
                output.append("opaque type descriptor accessor key for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.OpaqueTypeDescriptorAccessorVar -> {
                output.append("opaque type descriptor accessor var for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Reflection Metadata =====
            NodeKind.ReflectionMetadataBuiltinDescriptor -> {
                output.append("reflection metadata builtin descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ReflectionMetadataFieldDescriptor -> {
                output.append("reflection metadata field descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ReflectionMetadataAssocTypeDescriptor -> {
                output.append("reflection metadata associated type descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ReflectionMetadataSuperclassDescriptor -> {
                output.append("reflection metadata superclass descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.Uniquable -> {
                output.append("uniquable ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.AssociatedTypeGenericParamRef -> {
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(".")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            // ===== Witness Tables =====
            NodeKind.ValueWitnessTable -> {
                output.append("value witness table for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ValueWitness -> {
                val kindNode = node.children.getOrNull(1)
                if (kindNode?.hasText == true) {
                    val kind = ValueWitnessKind.fromMangling(kindNode.text)
                    if (kind != null) {
                        output.append(kind.name)
                        output.append(" value witness for ")
                    } else {
                        output.append("value witness for ")
                    }
                } else {
                    output.append("value witness for ")
                }
                printNode(node.children.getOrNull(0), depth + 1)
                null
            }

            NodeKind.ProtocolWitnessTable -> {
                output.append("protocol witness table for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ProtocolWitnessTableAccessor -> {
                output.append("protocol witness table accessor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ProtocolWitness -> {
                output.append("protocol witness for ")
                printNode(node.children.getOrNull(1), depth + 1)
                output.append(" in conformance ")
                printNode(node.children.getOrNull(0), depth + 1)
                null
            }

            NodeKind.ProtocolConformance -> {
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(": ")
                printNode(node.children.getOrNull(1), depth + 1)
                if (node.numChildren > 2) {
                    output.append(" in ")
                    printNode(node.children.getOrNull(2), depth + 1)
                }
                null
            }

            NodeKind.ProtocolConformanceDescriptor -> {
                output.append("protocol conformance descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Requirements Base Descriptor =====
            NodeKind.ProtocolRequirementsBaseDescriptor -> {
                output.append("protocol requirements base descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Generic Protocol Witness Tables =====
            NodeKind.GenericProtocolWitnessTable -> {
                output.append("generic protocol witness table for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.GenericProtocolWitnessTableInstantiationFunction -> {
                output.append("instantiation function for generic protocol witness table for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.ResilientProtocolWitnessTable -> {
                output.append("resilient protocol witness table for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Lazy Protocol Witness =====
            NodeKind.LazyProtocolWitnessTableAccessor -> {
                output.append("lazy protocol witness table accessor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.LazyProtocolWitnessTableCacheVariable -> {
                output.append("lazy protocol witness table cache variable for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Associated Type Accessors =====
            NodeKind.AssociatedTypeMetadataAccessor -> {
                output.append("associated type metadata accessor for ")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(" in ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.AssociatedTypeWitnessTableAccessor -> {
                output.append("associated type witness table accessor for ")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(" in ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.BaseWitnessTableAccessor -> {
                output.append("base witness table accessor for ")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(" in ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            // ===== Thunks =====
            NodeKind.PartialApplyForwarder -> {
                if (options.shortenPartialApply) {
                    output.append("partial apply")
                } else {
                    output.append("partial apply forwarder")
                    if (node.numChildren > 0) {
                        output.append(" for ")
                        printNode(node.getFirstChild(), depth + 1)
                    }
                }
                null
            }

            NodeKind.PartialApplyObjCForwarder -> {
                if (options.shortenPartialApply) {
                    output.append("partial apply")
                } else {
                    output.append("partial apply ObjC forwarder")
                    if (node.numChildren > 0) {
                        output.append(" for ")
                        printNode(node.getFirstChild(), depth + 1)
                    }
                }
                null
            }

            NodeKind.ReabstractionThunk,
            NodeKind.ReabstractionThunkHelper -> {
                if (options.shortenThunk) {
                    output.append("thunk")
                } else {
                    output.append("reabstraction thunk")
                    if (node.kind == NodeKind.ReabstractionThunkHelper) {
                        output.append(" helper")
                    }
                    val genSig = node.children.find { it.kind == NodeKind.DependentGenericSignature }
                    if (genSig != null) {
                        output.append(" ")
                        printNode(genSig, depth + 1)
                    }
                    output.append(" from ")
                    printNode(node.children.find { it.kind == NodeKind.Type }, depth + 1)
                    output.append(" to ")
                    printNode(node.children.lastOrNull { it.kind == NodeKind.Type }, depth + 1)
                }
                null
            }

            NodeKind.CurryThunk -> {
                output.append("curry thunk of ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.DispatchThunk -> {
                output.append("dispatch thunk of ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            NodeKind.MethodDescriptor -> {
                output.append("method descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Protocol Descriptor =====
            NodeKind.ProtocolDescriptor -> {
                output.append("protocol descriptor for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Async Function Pointer =====
            NodeKind.AsyncFunctionPointer -> {
                output.append("async function pointer to ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Enum Case =====
            NodeKind.EnumCase -> {
                output.append("enum case for ")
                printNode(node.getFirstChild(), depth + 1)
                null
            }

            // ===== Associated Conformance Descriptor =====
            NodeKind.AssociatedConformanceDescriptor -> {
                output.append("associated conformance descriptor for ")
                // type.assocTypePath : protocol
                val type = node.children.getOrNull(0)
                val assocPath = node.children.getOrNull(1)
                val proto = node.children.getOrNull(2)
                printNode(type, depth + 1)
                output.append(".")
                printAssocTypePath(assocPath, depth)
                output.append(": ")
                printNode(proto, depth + 1)
                null
            }

            NodeKind.DefaultAssociatedConformanceAccessor -> {
                output.append("default associated conformance accessor for ")
                val type = node.children.getOrNull(0)
                val assocPath = node.children.getOrNull(1)
                val proto = node.children.getOrNull(2)
                printNode(type, depth + 1)
                output.append(".")
                printAssocTypePath(assocPath, depth)
                output.append(": ")
                printNode(proto, depth + 1)
                null
            }

            NodeKind.BaseConformanceDescriptor -> {
                output.append("base conformance descriptor for ")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(": ")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.AssociatedTypeDescriptor -> {
                output.append("associated type descriptor for ")
                printNode(node.children.getOrNull(0), depth + 1)
                output.append(".")
                printNode(node.children.getOrNull(1), depth + 1)
                null
            }

            NodeKind.AssocTypePath -> {
                printAssocTypePath(node, depth)
                null
            }

            NodeKind.DependentAssociatedTypeRef -> {
                printNode(node.children.getOrNull(0), depth + 1)
                if (node.numChildren > 1) {
                    output.append(":")
                    printNode(node.children.getOrNull(1), depth + 1)
                }
                null
            }

            // ===== Async Resume Partial Functions =====
            NodeKind.AsyncAwaitResumePartialFunction -> {
                output.append("(")
                printNode(node.getFirstChild(), depth + 1)
                output.append(").(")
                if (options.showAsyncResumePartial) {
                    output.append("await resume partial function")
                } else {
                    output.append("1)")
                }
                null
            }

            NodeKind.AsyncSuspendResumePartialFunction -> {
                output.append("(")
                printNode(node.getFirstChild(), depth + 1)
                output.append(").(")
                if (options.showAsyncResumePartial) {
                    output.append("suspend resume partial function")
                } else {
                    output.append("2)")
                }
                null
            }

            // ===== Closures =====
            NodeKind.ExplicitClosure -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = false, extraName = "closure #", extraIndex = node.children.find { it.kind == NodeKind.Index }?.index?.toInt() ?: -1)
            }

            NodeKind.ImplicitClosure -> {
                printEntity(node, depth, asPrefixContext, TypePrinting.FunctionStyle, hasName = false, extraName = "implicit closure #", extraIndex = node.children.find { it.kind == NodeKind.Index }?.index?.toInt() ?: -1)
            }

            // ===== Specializations =====
            NodeKind.GenericSpecialization,
            NodeKind.GenericSpecializationNotReAbstracted -> {
                if (options.displayGenericSpecializations) {
                    output.append("generic specialization <")
                    var first = true
                    for (child in node) {
                        if (child.kind == NodeKind.GenericSpecializationParam) {
                            if (!first) output.append(", ")
                            first = false
                            printNode(child.getFirstChild(), depth + 1)
                        }
                    }
                    output.append("> of ")
                }
                printNode(node.children.lastOrNull(), depth + 1)
                null
            }

            NodeKind.FunctionSignatureSpecialization -> {
                output.append("function signature specialization of ")
                printNode(node.children.lastOrNull(), depth + 1)
                null
            }

            // ===== Default/Fallback =====
            NodeKind.LabelList -> {
                // Don't print label lists directly
                null
            }

            NodeKind.FirstElementMarker -> {
                null
            }

            // ===== Error Types =====
            NodeKind.ErrorType -> {
                output.append("<ERROR TYPE>")
                null
            }

            // Handle the rest with a generic fallback
            else -> {
                // For unhandled nodes, try to print children meaningfully
                if (node.hasText) {
                    output.append(node.text)
                } else if (node.numChildren > 0) {
                    printChildren(node, depth)
                } else {
                    output.append("<<")
                    output.append(node.kind.name)
                    output.append(">>")
                }
                null
            }
        }
    }

    // ===== Helper Methods =====

    private fun printChildren(node: Node, depth: Int, separator: String? = null) {
        var first = true
        for (child in node) {
            if (separator != null && !first) {
                output.append(separator)
            }
            first = false
            printNode(child, depth + 1)
        }
    }

    private fun shouldPrintModule(moduleName: String): Boolean {
        if (!options.displayModuleNames) return false
        if (moduleName == STDLIB_NAME && !options.displayStdlibModule) return false
        if (moduleName == OBJC_MODULE && !options.displayObjCModule) return false
        if (moduleName.startsWith(LLDB_EXPR_PREFIX) && !options.displayDebuggerGeneratedModule) return false
        if (moduleName == options.hidingCurrentModule) return false
        return true
    }

    private fun shouldPrintContext(context: Node?): Boolean {
        if (!options.qualifyEntities) return false
        if (context == null) return false
        if (context.kind == NodeKind.Module) {
            return shouldPrintModule(context.text)
        }
        return true
    }

    // ===== Nominal Type Printing =====

    private fun printNominalType(node: Node, depth: Int, asPrefixContext: Boolean): Node? {
        // Context (module/parent type)
        val context = node.children.getOrNull(0)
        if (context != null && shouldPrintContext(context)) {
            val start = output.length
            val postfix = printNode(context, depth + 1, asPrefixContext = true)
            // Was context printed as prefix?
            if (output.length > start) {
                output.append(".")
            }
        }

        // Name
        val name = node.children.getOrNull(1)
        if (name != null) {
            printNode(name, depth + 1)
        }

        return null
    }

    // ===== Bound Generic Type Printing =====

    private fun printBoundGenericType(node: Node, depth: Int): Node? {
        if (node.numChildren < 2) return null

        // Check for sugar types
        if (options.synthesizeSugarOnTypes) {
            val sugar = findSugarType(node)
            when (sugar) {
                SugarType.Optional -> {
                    val typeList = node.children.getOrNull(1)
                    if (typeList != null && typeList.numChildren == 1) {
                        val inner = typeList.getFirstChild()
                        val needsParens = !isSimpleType(inner)
                        if (needsParens) output.append("(")
                        printNode(inner, depth + 1)
                        if (needsParens) output.append(")")
                        output.append("?")
                        return null
                    }
                }
                SugarType.Array -> {
                    val typeList = node.children.getOrNull(1)
                    if (typeList != null && typeList.numChildren == 1) {
                        output.append("[")
                        printNode(typeList.getFirstChild(), depth + 1)
                        output.append("]")
                        return null
                    }
                }
                SugarType.Dictionary -> {
                    val typeList = node.children.getOrNull(1)
                    if (typeList != null && typeList.numChildren == 2) {
                        output.append("[")
                        printNode(typeList.children[0], depth + 1)
                        output.append(" : ")
                        printNode(typeList.children[1], depth + 1)
                        output.append("]")
                        return null
                    }
                }
                SugarType.None -> {}
            }
        }

        // Regular generic type
        printNode(node.children[0], depth + 1)
        output.append("<")
        printChildren(node.children[1], depth, separator = ", ")
        output.append(">")
        return null
    }

    private enum class SugarType { None, Optional, Array, Dictionary }

    private fun findSugarType(node: Node): SugarType {
        val baseType = node.children.getOrNull(0)?.let { unwrapType(it) } ?: return SugarType.None

        // Check if it's a Swift type
        val module = baseType.children.getOrNull(0)
        val name = baseType.children.getOrNull(1)

        if (module?.kind != NodeKind.Module || module.text != STDLIB_NAME) return SugarType.None
        val typeName = when (name?.kind) {
            NodeKind.Identifier -> name.text
            else -> return SugarType.None
        }

        return when {
            typeName == "Optional" && node.kind == NodeKind.BoundGenericEnum -> SugarType.Optional
            typeName == "Array" && node.kind == NodeKind.BoundGenericStructure -> SugarType.Array
            typeName == "Dictionary" && node.kind == NodeKind.BoundGenericStructure -> SugarType.Dictionary
            else -> SugarType.None
        }
    }

    private fun unwrapType(node: Node): Node {
        return if (node.kind == NodeKind.Type && node.numChildren > 0) {
            node.getFirstChild()
        } else {
            node
        }
    }

    private fun isSimpleType(node: Node): Boolean {
        val unwrapped = unwrapType(node)
        return when (unwrapped.kind) {
            NodeKind.Class, NodeKind.Structure, NodeKind.Enum, NodeKind.Protocol,
            NodeKind.TypeAlias, NodeKind.Module, NodeKind.Identifier,
            NodeKind.BoundGenericClass, NodeKind.BoundGenericStructure,
            NodeKind.BoundGenericEnum, NodeKind.BoundGenericProtocol,
            NodeKind.BuiltinTypeName, NodeKind.DependentGenericParamType,
            NodeKind.Tuple, NodeKind.Metatype, NodeKind.ExistentialMetatype -> true
            else -> false
        }
    }

    // ===== Entity Printing =====

    private enum class TypePrinting { NoType, WithColon, FunctionStyle }

    private fun printEntity(
        node: Node,
        depth: Int,
        asPrefixContext: Boolean,
        typePrinting: TypePrinting,
        hasName: Boolean,
        extraName: String = "",
        extraIndex: Int = -1,
        overwriteName: String = ""
    ): Node? {
        var entity = node
        var genericTypeList: Node? = null

        // Handle BoundGenericFunction
        if (entity.kind == NodeKind.BoundGenericFunction && entity.numChildren > 0) {
            genericTypeList = entity.children.getOrNull(1)
            entity = entity.getFirstChild()
        }

        val context = entity.children.getOrNull(0)

        // Print context as prefix if applicable
        if (context != null && shouldPrintContext(context)) {
            val start = output.length
            printNode(context, depth + 1, asPrefixContext = true)
            if (output.length > start) {
                output.append(".")
            }
        }

        // Print name
        if (overwriteName.isNotEmpty()) {
            output.append(overwriteName)
        } else if (extraName.isNotEmpty()) {
            output.append(extraName)
            if (extraIndex >= 0) {
                output.append(extraIndex + 1)
            }
        } else if (hasName && entity.numChildren > 1) {
            val nameNode = entity.children[1]
            printNode(nameNode, depth + 1)
        }

        // Print type
        if (typePrinting != TypePrinting.NoType && options.displayEntityTypes) {
            val typeNode = entity.children.find { it.kind == NodeKind.Type }
            if (typeNode != null) {
                val actualType = typeNode.getFirstChild()

                if (typePrinting == TypePrinting.WithColon) {
                    output.append(" : ")
                    printNode(actualType, depth + 1)
                } else if (typePrinting == TypePrinting.FunctionStyle) {
                    // Check if it's actually a function type
                    val typeToCheck = skipDependentGenericType(actualType)
                    if (isFunctionType(typeToCheck)) {
                        printFunctionType(null, actualType, depth)
                    } else {
                        output.append(" : ")
                        printNode(actualType, depth + 1)
                    }
                }
            }
        }

        return null
    }

    private fun skipDependentGenericType(node: Node): Node {
        return if (node.kind == NodeKind.DependentGenericType && node.numChildren > 1) {
            val inner = node.children[1]
            if (inner.kind == NodeKind.Type && inner.numChildren > 0) {
                inner.getFirstChild()
            } else inner
        } else node
    }

    private fun isFunctionType(node: Node): Boolean {
        return when (node.kind) {
            NodeKind.FunctionType, NodeKind.NoEscapeFunctionType,
            NodeKind.UncurriedFunctionType, NodeKind.CFunctionPointer,
            NodeKind.ThinFunctionType, NodeKind.AutoClosureType,
            NodeKind.EscapingAutoClosureType -> true
            else -> false
        }
    }

    // ===== Accessor Printing =====

    private fun printAccessor(node: Node, depth: Int, accessorName: String): Node? {
        // Accessor wraps a Variable node
        val variable = node.getFirstChild()
        printNode(variable, depth + 1)
        output.append(".")
        output.append(accessorName)
        return null
    }

    // ===== Function Type Printing =====

    private fun printFunctionType(labelList: Node?, node: Node, depth: Int) {
        // Print any function type annotations
        when (node.kind) {
            NodeKind.AutoClosureType,
            NodeKind.EscapingAutoClosureType -> output.append("@autoclosure ")
            NodeKind.ThinFunctionType -> output.append("@convention(thin) ")
            NodeKind.CFunctionPointer -> output.append("@convention(c) ")
            NodeKind.ObjCBlock -> output.append("@convention(block) ")
            NodeKind.EscapingObjCBlock -> output.append("@escaping @convention(block) ")
            else -> {}
        }

        // Handle DependentGenericType wrapper
        val actualNode = if (node.kind == NodeKind.DependentGenericType && node.numChildren > 1) {
            // Print generic signature first
            val genSig = node.children[0]
            output.append("<")
            printGenericSignatureParams(genSig, depth)
            output.append(">")

            // Get the function type inside
            val inner = node.children[1]
            if (inner.kind == NodeKind.Type && inner.numChildren > 0) {
                inner.getFirstChild()
            } else inner
        } else node

        // Gather components
        var argIndex = actualNode.numChildren - 2
        var startIndex = 0
        var isAsync = false
        var isThrowing = false
        var typedThrows: Node? = null
        var isSendable = false

        // Check for various attributes at the start
        for (i in 0 until actualNode.numChildren) {
            val child = actualNode.children[i]
            when (child.kind) {
                NodeKind.ConcurrentFunctionType -> {
                    isSendable = true
                    startIndex++
                }
                NodeKind.AsyncAnnotation -> {
                    isAsync = true
                    startIndex++
                }
                NodeKind.ThrowsAnnotation -> {
                    isThrowing = true
                    startIndex++
                }
                NodeKind.TypedThrowsAnnotation -> {
                    typedThrows = child
                    startIndex++
                }
                NodeKind.GlobalActorFunctionType,
                NodeKind.DifferentiableFunctionType,
                NodeKind.IsolatedAnyFunctionType,
                NodeKind.NonIsolatedCallerFunctionType,
                NodeKind.SendingResultFunctionType -> {
                    startIndex++
                }
                else -> break
            }
        }

        if (isSendable) {
            output.append("@Sendable ")
        }

        // Print parameters
        argIndex = actualNode.numChildren - 2
        if (argIndex >= startIndex) {
            printFunctionParams(actualNode.children[argIndex], depth)
        } else {
            output.append("()")
        }

        // Print async
        if (isAsync) {
            output.append(" async")
        }

        // Print throws
        if (isThrowing) {
            output.append(" throws")
        } else if (typedThrows != null) {
            output.append(" throws(")
            printNode(typedThrows.getFirstChild(), depth + 1)
            output.append(")")
        }

        // Print return type
        val returnIndex = actualNode.numChildren - 1
        if (returnIndex >= startIndex) {
            output.append(" -> ")
            printNode(actualNode.children[returnIndex], depth + 1)
        }
    }

    private fun printFunctionParams(node: Node, depth: Int) {
        output.append("(")
        when (node.kind) {
            NodeKind.ArgumentTuple -> {
                // ArgumentTuple contains the parameter type
                if (node.numChildren > 0) {
                    val paramType = node.getFirstChild()
                    // If it's a tuple, print its elements
                    val actualType = if (paramType.kind == NodeKind.Type && paramType.numChildren > 0) {
                        paramType.getFirstChild()
                    } else paramType

                    if (actualType.kind == NodeKind.Tuple) {
                        printChildren(actualType, depth, separator = ", ")
                    } else if (actualType.kind != NodeKind.EmptyList) {
                        printNode(paramType, depth + 1)
                    }
                }
            }
            NodeKind.Type -> {
                val actualType = if (node.numChildren > 0) node.getFirstChild() else node
                if (actualType.kind == NodeKind.Tuple) {
                    printChildren(actualType, depth, separator = ", ")
                } else if (actualType.kind != NodeKind.EmptyList) {
                    printNode(node, depth + 1)
                }
            }
            else -> {
                printNode(node, depth + 1)
            }
        }
        output.append(")")
    }

    // ===== Generic Signature Printing =====

    private fun printGenericSignature(node: Node, depth: Int) {
        output.append("<")
        printGenericSignatureParams(node, depth)
        output.append(">")
    }

    private fun printGenericSignatureParams(node: Node, depth: Int) {
        // First pass: print parameter names
        var depth0Count = 0
        for (child in node) {
            if (child.kind == NodeKind.DependentGenericParamCount) {
                val count = child.index.toInt()
                for (i in 0 until count) {
                    if (depth0Count > 0 || i > 0) output.append(", ")
                    output.append(genericParameterName(0, (depth0Count + i).toLong()))
                }
                depth0Count += count
            }
        }

        // Second pass: print requirements
        var firstReq = true
        for (child in node) {
            when (child.kind) {
                NodeKind.DependentGenericConformanceRequirement,
                NodeKind.DependentGenericSameTypeRequirement,
                NodeKind.DependentGenericLayoutRequirement -> {
                    if (firstReq) {
                        output.append(" where ")
                        firstReq = false
                    } else {
                        output.append(", ")
                    }
                    printNode(child, depth + 1)
                }
                else -> {}
            }
        }
    }

    // ===== Extension Printing =====

    private fun printExtension(node: Node, depth: Int, asPrefixContext: Boolean): Node? {
        val module = node.children.getOrNull(0)
        val type = node.children.getOrNull(1)

        output.append("(extension in ")
        printNode(module, depth + 1)
        output.append("):")
        printNode(type, depth + 1)

        return null
    }

    // ===== Associated Type Path Printing =====

    private fun printAssocTypePath(node: Node?, depth: Int) {
        if (node == null) return
        var first = true
        for (child in node) {
            if (!first) output.append(".")
            first = false
            if (child.kind == NodeKind.DependentAssociatedTypeRef) {
                printNode(child.children.getOrNull(0), depth + 1)
            } else {
                printNode(child, depth + 1)
            }
        }
    }
}

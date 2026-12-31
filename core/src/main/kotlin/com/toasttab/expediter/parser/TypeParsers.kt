/*
 * Copyright (c) 2026 Toast Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.toasttab.expediter.parser

import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.FieldAccessType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import com.toasttab.expediter.types.VersionRequirements
import com.toasttab.expediter.types.VersionScope
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassReader.SKIP_CODE
import org.objectweb.asm.ClassReader.SKIP_DEBUG
import org.objectweb.asm.ClassReader.SKIP_FRAMES
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ConstantDynamic
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Opcodes.ASM9
import org.objectweb.asm.Type
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import java.io.InputStream

/**
 * Annotations that declare that a type or a member requires a version of the platform.
 */
private val REQUIRES_VERSION_ANNOTATIONS = setOf(
    "Landroidx/annotation/RequiresApi;",
    "Landroid/support/annotation/RequiresApi;"
)

/**
 * @return the name of the method that declares the lambda that is compiled into the method called [name]
 * or `null` if the name is not that of a lambda
 */
private fun lambdaDeclaringMethodName(name: String): String? {
    return if (name.startsWith("lambda$")) {
        // javac: lambda$method$0
        name.substring("lambda$".length).substringBeforeLast('$')
    } else {
        // kotlinc: method$lambda$0 or, for a nested lambda, method$lambda$0$lambda$1
        val index = name.indexOf("\$lambda$")

        if (index > 0) name.substring(0, index) else null
    }
}

object TypeParsers {
    // debug information and stack map frames are never inspected, so there is no need to decode them
    fun applicationType(stream: InputStream, source: ClassfileSource) = ApplicationTypeParser(source).apply {
        ClassReader(stream).accept(this, SKIP_DEBUG or SKIP_FRAMES)
    }.get()

    // type descriptors only describe declarations, so method bodies can be skipped altogether
    fun typeDescriptor(stream: InputStream) = TypeDescriptorParser().apply {
        ClassReader(stream).accept(this, SKIP_CODE or SKIP_DEBUG or SKIP_FRAMES)
    }.get()
}

/**
 * The references made by some of the code of a type.
 */
private class References {
    val refs: MutableSet<MemberAccess> = hashSetOf()
    val referencedTypes: MutableSet<String> = hashSetOf()

    fun addAll(other: References) {
        refs.addAll(other.refs)
        referencedTypes.addAll(other.referencedTypes)
    }
}

/**
 * Reads the version out of an annotation such as `@RequiresApi(26)` or `@RequiresApi(api = 26)`.
 */
private class RequiredVersionReader(private val consumer: (Int) -> Unit) : AnnotationVisitor(ASM9) {
    private var version = 0

    override fun visit(name: String?, value: Any?) {
        if ((name == "value" || name == "api") && value is Int) {
            version = maxOf(version, value)
        }
    }

    override fun visitEnd() {
        consumer(version)
    }
}

private class ApplicationTypeParser(private val source: ClassfileSource) : ClassVisitor(ASM9, TypeDescriptorParser()) {
    // references made by the code that does not declare to require a version of the platform
    private val unrestricted = References()

    // references made by the members that require a version of the platform, by version
    private val restricted = hashMapOf<Int, References>()

    // references made by the methods that lambdas are compiled into; whether they require a version
    // depends on the methods that they are declared in, which is only known once the whole type is parsed
    private val lambdas = mutableListOf<Pair<MemberSymbolicReference, References>>()

    private val methodNames = hashMapOf<String, MutableList<MemberSymbolicReference>>()
    private val memberVersions = hashMapOf<MemberSymbolicReference, Int>()

    private val interfaceMethodOwners: MutableSet<String> = hashSetOf()
    private val classMethodOwners: MutableSet<String> = hashSetOf()

    private var name: String? = null
    private var typeVersion: Int? = null
    private var enclosingType: String? = null
    private var enclosingMethod: MemberSymbolicReference? = null

    private fun restricted(version: Int) = restricted.getOrPut(version) { References() }

    fun get(): ApplicationType {
        for ((lambda, references) in lambdas) {
            val version = lambdaVersion(lambda.name)

            if (version == null) {
                unrestricted.addAll(references)
            } else {
                memberVersions[lambda] = version
                restricted(version).addAll(references)
            }
        }

        val descriptor = (cv as TypeDescriptorParser).get()

        if (restricted.isEmpty()) {
            val requirements = if (typeVersion == null && enclosingType == null) {
                VersionRequirements.NONE
            } else {
                VersionRequirements(typeVersion, enclosingType, enclosingMethod)
            }

            return ApplicationType(
                descriptor,
                unrestricted.refs,
                unrestricted.referencedTypes,
                source,
                interfaceMethodOwners,
                classMethodOwners,
                requirements
            )
        }

        val all = References().apply {
            addAll(unrestricted)
            restricted.values.forEach(::addAll)
        }

        val scopes = listOf(VersionScope(null, unrestricted.refs, unrestricted.referencedTypes)) +
            restricted.entries.sortedBy { it.key }.map { (version, references) ->
                VersionScope(version, references.refs, references.referencedTypes)
            }

        return ApplicationType(
            descriptor,
            all.refs,
            all.referencedTypes,
            source,
            interfaceMethodOwners,
            classMethodOwners,
            VersionRequirements(typeVersion, enclosingType, enclosingMethod, memberVersions, scopes)
        )
    }

    /**
     * The body of a lambda is compiled into a synthetic method of the type that declares the lambda. Annotations
     * of the method that declares the lambda are not carried over, but its name is: javac names the synthetic method
     * `lambda$method$0`, and kotlinc names it `method$lambda$0`.
     *
     * @return the version required by the method that declares the lambda. If the method is overloaded, the lambda
     * can be declared in any of the overloads, so this is the earliest version required by all of them.
     */
    private fun lambdaVersion(lambdaName: String): Int? {
        val declaringName = when (val name = lambdaDeclaringMethodName(lambdaName)) {
            "new" -> "<init>"
            "static" -> "<clinit>"
            else -> name
        }

        val candidates = methodNames[declaringName] ?: return null

        return candidates.minOf { memberVersions[it] ?: return null }
    }

    override fun visit(version: Int, access: Int, name: String, signature: String?, superName: String?, interfaces: Array<out String>) {
        this.name = name

        super.visit(version, access, name, signature, superName, interfaces)
    }

    override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
        return if (descriptor in REQUIRES_VERSION_ANNOTATIONS) {
            RequiredVersionReader { typeVersion = it }
        } else {
            null
        }
    }

    // local and anonymous classes
    override fun visitOuterClass(owner: String, name: String?, descriptor: String?) {
        enclosingType = owner

        if (name != null && descriptor != null) {
            enclosingMethod = MemberSymbolicReference(name, descriptor)
        }
    }

    // member classes
    override fun visitInnerClass(name: String, outerName: String?, innerName: String?, access: Int) {
        if (name == this.name && outerName != null) {
            enclosingType = outerName
        }
    }

    override fun visitField(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        value: Any?
    ): FieldVisitor? {
        super.visitField(access, name, descriptor, signature, value)

        return object : FieldVisitor(ASM9) {
            private var version: Int? = null

            override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
                return if (descriptor in REQUIRES_VERSION_ANNOTATIONS) {
                    RequiredVersionReader { version = it }
                } else {
                    null
                }
            }

            override fun visitEnd() {
                val references = version?.let {
                    memberVersions[MemberSymbolicReference(name, descriptor)] = it
                    restricted(it)
                } ?: unrestricted

                references.referencedTypes.addAll(SignatureParser.parseType(descriptor).referencedTypes())
            }
        }
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?
    ): MethodVisitor {
        super.visitMethod(access, name, descriptor, signature, exceptions)

        val method = MemberSymbolicReference(name, descriptor)
        val isLambda = lambdaDeclaringMethodName(name) != null

        if (!isLambda) {
            methodNames.getOrPut(name) { mutableListOf() }.add(method)
        }

        return object : MethodVisitor(ASM9) {
            // Annotations are visited before the code, so, by the time the first reference is recorded,
            // it is known whether the method requires a version of the platform.
            private var references = if (isLambda) References().also { lambdas.add(method to it) } else unrestricted
            private val referencedTypes get() = references.referencedTypes
            private val refs get() = references.refs

            override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
                return if (!isLambda && descriptor in REQUIRES_VERSION_ANNOTATIONS) {
                    RequiredVersionReader {
                        memberVersions[method] = it
                        references = restricted(it)
                    }
                } else {
                    null
                }
            }

            override fun visitEnd() {
                // the types in the descriptor of a method are needed to declare it, so they belong with its code
                referencedTypes.addAll(SignatureParser.parseMethod(descriptor).referencedTypes())
            }

            override fun visitMethodInsn(
                opcode: Int,
                owner: String,
                name: String,
                descriptor: String,
                isInterface: Boolean
            ) {
                val invokeType = when (opcode) {
                    Opcodes.INVOKEVIRTUAL -> MethodAccessType.VIRTUAL
                    Opcodes.INVOKESPECIAL -> MethodAccessType.SPECIAL
                    Opcodes.INVOKEINTERFACE -> MethodAccessType.INTERFACE
                    Opcodes.INVOKESTATIC -> MethodAccessType.STATIC
                    else -> MethodAccessType.OTHER // e.g. indy
                }

                refs.add(
                    MemberAccess.MethodAccess(
                        owner,
                        null,
                        MemberSymbolicReference(name, descriptor),
                        invokeType
                    )
                )

                referencedTypes.addAll(SignatureParser.parseMethod(descriptor).referencedTypes())

                val ownerType = SignatureParser.parseInternalType(owner)

                if (ownerType.isArray()) {
                    // methods can be invoked on arrays, e.g. `Foo[].clone()`, in which case
                    // the owner is an array descriptor, and the referenced type is its element type
                    referencedTypes.addAll(ownerType.referencedTypes())
                } else {
                    referencedTypes.add(owner)
                }

                // whether the constant pool entry is an InterfaceMethodref or a Methodref
                if (isInterface) {
                    interfaceMethodOwners.add(owner)
                } else {
                    classMethodOwners.add(owner)
                }
            }

            override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                val type = if (opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC) {
                    FieldAccessType.STATIC
                } else {
                    FieldAccessType.INSTANCE
                }

                refs.add(
                    MemberAccess.FieldAccess(
                        owner,
                        null,
                        MemberSymbolicReference(name, descriptor),
                        type
                    )
                )

                referencedTypes.addAll(SignatureParser.parseType(descriptor).referencedTypes())
                referencedTypes.add(owner)
            }

            override fun visitInvokeDynamicInsn(
                name: String,
                descriptor: String,
                bootstrapMethodHandle: Handle,
                vararg bootstrapMethodArguments: Any?
            ) {
                referencedTypes.addAll(SignatureParser.parseMethod(descriptor).referencedTypes())

                // The bootstrap method itself (e.g. LambdaMetafactory) is deliberately not recorded:
                // it is typically desugared on platforms that do not provide it. The method handles
                // passed to it, however, are the targets of method references and lambdas,
                // and are linked just like regular member accesses.
                for (argument in bootstrapMethodArguments) {
                    visitBootstrapMethodArgument(argument)
                }
            }

            private fun visitBootstrapMethodArgument(argument: Any?) {
                when (argument) {
                    is Handle -> visitHandle(argument)
                    is Type -> if (argument.sort == Type.METHOD) {
                        referencedTypes.addAll(SignatureParser.parseMethod(argument.descriptor).referencedTypes())
                    } else {
                        referencedTypes.addAll(SignatureParser.parseType(argument.descriptor).referencedTypes())
                    }
                    is ConstantDynamic -> for (i in 0 until argument.bootstrapMethodArgumentCount) {
                        visitBootstrapMethodArgument(argument.getBootstrapMethodArgument(i))
                    }
                }
            }

            private fun visitHandle(handle: Handle) {
                val ref = MemberSymbolicReference(handle.name, handle.desc)

                when (handle.tag) {
                    Opcodes.H_GETFIELD, Opcodes.H_PUTFIELD ->
                        refs.add(MemberAccess.FieldAccess(handle.owner, null, ref, FieldAccessType.INSTANCE))
                    Opcodes.H_GETSTATIC, Opcodes.H_PUTSTATIC ->
                        refs.add(MemberAccess.FieldAccess(handle.owner, null, ref, FieldAccessType.STATIC))
                    Opcodes.H_INVOKEVIRTUAL ->
                        refs.add(MemberAccess.MethodAccess(handle.owner, null, ref, MethodAccessType.VIRTUAL))
                    Opcodes.H_INVOKESTATIC ->
                        refs.add(MemberAccess.MethodAccess(handle.owner, null, ref, MethodAccessType.STATIC))
                    Opcodes.H_INVOKESPECIAL, Opcodes.H_NEWINVOKESPECIAL ->
                        refs.add(MemberAccess.MethodAccess(handle.owner, null, ref, MethodAccessType.SPECIAL))
                    Opcodes.H_INVOKEINTERFACE ->
                        refs.add(MemberAccess.MethodAccess(handle.owner, null, ref, MethodAccessType.INTERFACE))
                }

                if (handle.tag <= Opcodes.H_PUTSTATIC) {
                    referencedTypes.addAll(SignatureParser.parseType(handle.desc).referencedTypes())
                } else {
                    referencedTypes.addAll(SignatureParser.parseMethod(handle.desc).referencedTypes())
                }

                referencedTypes.add(handle.owner)
            }

            override fun visitTryCatchBlock(start: Label?, end: Label?, handler: Label?, type: String?) {
                if (type != null) {
                    referencedTypes.add(type)
                }
            }

            override fun visitTypeInsn(opcode: Int, type: String) {
                referencedTypes.addAll(SignatureParser.parseInternalType(type).referencedTypes())
            }

            override fun visitMultiANewArrayInsn(descriptor: String, numDimensions: Int) {
                referencedTypes.addAll(SignatureParser.parseType(descriptor).referencedTypes())
            }

            override fun visitLdcInsn(value: Any?) {
                // class literals, e.g. `Foo.class`, and method type constants
                if (value is Type) {
                    if (value.sort == Type.METHOD) {
                        referencedTypes.addAll(SignatureParser.parseMethod(value.descriptor).referencedTypes())
                    } else {
                        referencedTypes.addAll(SignatureParser.parseType(value.descriptor).referencedTypes())
                    }
                }
            }
        }
    }
}

private class TypeDescriptorParser : ClassVisitor(ASM9) {
    private val builder = TypeDescriptor.Builder()
    private val methods = mutableListOf<MemberDescriptor>()
    private val fields = mutableListOf<MemberDescriptor>()

    fun get(): TypeDescriptor {
        builder.methods = methods
        builder.fields = fields

        return builder.build()
    }

    override fun visit(
        version: Int,
        access: Int,
        name: String,
        signature: String?,
        superName: String?,
        interfaces: Array<out String>
    ) {
        builder.name = name
        builder.superName = superName
        builder.flavor = AttributeParser.flavor(access)
        builder.extensibility = AttributeParser.extensibility(access)
        builder.protection = AttributeParser.protection(access)
        builder.interfaces = interfaces.toList()
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?
    ): MethodVisitor? {
        methods.add(
            MemberDescriptor {
                ref = SymbolicReference {
                    this.name = name
                    this.signature = descriptor
                }
                declaration = AttributeParser.declaration(access)
                protection = AttributeParser.protection(access)
            }
        )

        return null
    }

    override fun visitField(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        value: Any?
    ): FieldVisitor? {
        fields.add(
            MemberDescriptor {
                ref = SymbolicReference {
                    this.name = name
                    this.signature = descriptor
                }
                declaration = AttributeParser.declaration(access)
                protection = AttributeParser.protection(access)
            }
        )

        return null
    }
}

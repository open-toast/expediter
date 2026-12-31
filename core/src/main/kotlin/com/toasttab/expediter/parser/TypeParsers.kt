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

object TypeParsers {
    // debug information and stack map frames are never inspected, so there is no need to decode them
    fun applicationType(stream: InputStream, source: ClassfileSource) = applicationType(stream, source, StringInterner())

    /**
     * Parses a class file, sharing the strings of the type with the other types that are parsed with the same [interner].
     */
    fun applicationType(stream: InputStream, source: ClassfileSource, interner: StringInterner) = ApplicationTypeParser(source, interner).apply {
        ClassReader(stream).accept(this, SKIP_DEBUG or SKIP_FRAMES)
    }.get()

    // type descriptors only describe declarations, so method bodies can be skipped altogether
    fun typeDescriptor(stream: InputStream) = TypeDescriptorParser().apply {
        ClassReader(stream).accept(this, SKIP_CODE or SKIP_DEBUG or SKIP_FRAMES)
    }.get()
}

private class ApplicationTypeParser(private val source: ClassfileSource, private val interner: StringInterner) : ClassVisitor(ASM9, TypeDescriptorParser(interner)) {
    private val refs: MutableSet<MemberAccess> = hashSetOf()
    private val referencedTypes: MutableSet<String> = hashSetOf()
    private val interfaceMethodOwners: MutableSet<String> = hashSetOf()
    private val classMethodOwners: MutableSet<String> = hashSetOf()

    // The sets are copied into compact immutable sets, which take a fraction of the memory of hash sets.
    fun get() = ApplicationType(
        (cv as TypeDescriptorParser).get(),
        java.util.Set.copyOf(refs),
        java.util.Set.copyOf(referencedTypes),
        source,
        java.util.Set.copyOf(interfaceMethodOwners),
        java.util.Set.copyOf(classMethodOwners)
    )

    // Canonical instances of the strings of this class. The reader returns the same instance for the same constant,
    // so looking them up by identity avoids interning the same string for every instruction that refers to it.
    private val interned = java.util.IdentityHashMap<String, String>()

    private fun intern(s: String): String = interned.getOrPut(s) { interner.intern(s) }

    private fun reference(type: String) {
        referencedTypes.add(interner.intern(type))
    }

    private fun reference(types: Collection<String>) {
        for (type in types) {
            reference(type)
        }
    }

    // The same descriptors and type names are referenced over and over within a class, e.g. by every call of a method.
    // Each of them is only parsed the first time it is seen.
    private val seenDescriptors: MutableSet<String> = hashSetOf()
    private val seenInternalTypes: MutableSet<String> = hashSetOf()

    private fun referenceMethodDescriptor(descriptor: String) {
        if (seenDescriptors.add(descriptor)) {
            reference(SignatureParser.parseMethod(descriptor).referencedTypes())
        }
    }

    private fun referenceTypeDescriptor(descriptor: String) {
        if (seenDescriptors.add(descriptor)) {
            reference(SignatureParser.parseType(descriptor).referencedTypes())
        }
    }

    /**
     * References a type by its internal name, which is an array descriptor for arrays, e.g. when a method is invoked
     * on an array, as in `Foo[].clone()`, in which case the referenced type is the element type.
     */
    private fun referenceInternalType(type: String) {
        if (seenInternalTypes.add(type)) {
            if (type.startsWith('[')) {
                reference(SignatureParser.parseInternalType(type).referencedTypes())
            } else {
                reference(type)
            }
        }
    }

    private fun referenceType(type: Type) {
        if (type.sort == Type.METHOD) {
            referenceMethodDescriptor(type.descriptor)
        } else {
            referenceTypeDescriptor(type.descriptor)
        }
    }

    override fun visitField(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        value: Any?
    ): FieldVisitor? {
        referenceTypeDescriptor(descriptor)

        return super.visitField(access, name, descriptor, signature, value)
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<out String>?
    ): MethodVisitor {
        super.visitMethod(access, name, descriptor, signature, exceptions)

        referenceMethodDescriptor(descriptor)

        return object : MethodVisitor(ASM9) {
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
                        intern(owner),
                        null,
                        MemberSymbolicReference(intern(name), intern(descriptor)),
                        invokeType
                    )
                )

                referenceMethodDescriptor(descriptor)

                referenceInternalType(owner)

                // whether the constant pool entry is an InterfaceMethodref or a Methodref
                if (isInterface) {
                    interfaceMethodOwners.add(intern(owner))
                } else {
                    classMethodOwners.add(intern(owner))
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
                        intern(owner),
                        null,
                        MemberSymbolicReference(intern(name), intern(descriptor)),
                        type
                    )
                )

                referenceTypeDescriptor(descriptor)
                referenceInternalType(owner)
            }

            override fun visitInvokeDynamicInsn(
                name: String,
                descriptor: String,
                bootstrapMethodHandle: Handle,
                vararg bootstrapMethodArguments: Any?
            ) {
                referenceMethodDescriptor(descriptor)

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
                    is Type -> referenceType(argument)
                    is ConstantDynamic -> for (i in 0 until argument.bootstrapMethodArgumentCount) {
                        visitBootstrapMethodArgument(argument.getBootstrapMethodArgument(i))
                    }
                }
            }

            private fun visitHandle(handle: Handle) {
                val ref = MemberSymbolicReference(intern(handle.name), intern(handle.desc))
                val owner = intern(handle.owner)

                when (handle.tag) {
                    Opcodes.H_GETFIELD, Opcodes.H_PUTFIELD ->
                        refs.add(MemberAccess.FieldAccess(owner, null, ref, FieldAccessType.INSTANCE))
                    Opcodes.H_GETSTATIC, Opcodes.H_PUTSTATIC ->
                        refs.add(MemberAccess.FieldAccess(owner, null, ref, FieldAccessType.STATIC))
                    Opcodes.H_INVOKEVIRTUAL ->
                        refs.add(MemberAccess.MethodAccess(owner, null, ref, MethodAccessType.VIRTUAL))
                    Opcodes.H_INVOKESTATIC ->
                        refs.add(MemberAccess.MethodAccess(owner, null, ref, MethodAccessType.STATIC))
                    Opcodes.H_INVOKESPECIAL, Opcodes.H_NEWINVOKESPECIAL ->
                        refs.add(MemberAccess.MethodAccess(owner, null, ref, MethodAccessType.SPECIAL))
                    Opcodes.H_INVOKEINTERFACE ->
                        refs.add(MemberAccess.MethodAccess(owner, null, ref, MethodAccessType.INTERFACE))
                }

                if (handle.tag <= Opcodes.H_PUTSTATIC) {
                    referenceTypeDescriptor(handle.desc)
                } else {
                    referenceMethodDescriptor(handle.desc)
                }

                referenceInternalType(handle.owner)
            }

            override fun visitTryCatchBlock(start: Label?, end: Label?, handler: Label?, type: String?) {
                if (type != null) {
                    referenceInternalType(type)
                }
            }

            override fun visitTypeInsn(opcode: Int, type: String) {
                referenceInternalType(type)
            }

            override fun visitMultiANewArrayInsn(descriptor: String, numDimensions: Int) {
                referenceTypeDescriptor(descriptor)
            }

            override fun visitLdcInsn(value: Any?) {
                // class literals, e.g. `Foo.class`, and method type constants
                if (value is Type) {
                    referenceType(value)
                }
            }
        }
    }
}

private class TypeDescriptorParser(private val interner: StringInterner? = null) : ClassVisitor(ASM9) {
    private fun intern(s: String) = interner?.intern(s) ?: s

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
        builder.name = intern(name)
        builder.superName = superName?.let(::intern)
        builder.flavor = AttributeParser.flavor(access)
        builder.extensibility = AttributeParser.extensibility(access)
        builder.protection = AttributeParser.protection(access)
        builder.interfaces = interfaces.map(::intern)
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
                    this.name = intern(name)
                    this.signature = intern(descriptor)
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
                    this.name = intern(name)
                    this.signature = intern(descriptor)
                }
                declaration = AttributeParser.declaration(access)
                protection = AttributeParser.protection(access)
            }
        )

        return null
    }
}

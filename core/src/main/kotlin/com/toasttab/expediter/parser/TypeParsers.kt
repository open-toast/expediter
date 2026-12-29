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
    fun applicationType(stream: InputStream, source: ClassfileSource) = ApplicationTypeParser(source).apply {
        ClassReader(stream).accept(this, SKIP_DEBUG or SKIP_FRAMES)
    }.get()

    // type descriptors only describe declarations, so method bodies can be skipped altogether
    fun typeDescriptor(stream: InputStream) = TypeDescriptorParser().apply {
        ClassReader(stream).accept(this, SKIP_CODE or SKIP_DEBUG or SKIP_FRAMES)
    }.get()
}

private class ApplicationTypeParser(private val source: ClassfileSource) : ClassVisitor(ASM9, TypeDescriptorParser()) {
    private val refs: MutableSet<MemberAccess> = hashSetOf()
    private val referencedTypes: MutableSet<String> = hashSetOf()
    private val interfaceMethodOwners: MutableSet<String> = hashSetOf()
    private val classMethodOwners: MutableSet<String> = hashSetOf()

    fun get() = ApplicationType((cv as TypeDescriptorParser).get(), refs, referencedTypes, source, interfaceMethodOwners, classMethodOwners)

    override fun visitField(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        value: Any?
    ): FieldVisitor? {
        referencedTypes.addAll(SignatureParser.parseType(descriptor).referencedTypes())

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

        referencedTypes.addAll(SignatureParser.parseMethod(descriptor).referencedTypes())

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

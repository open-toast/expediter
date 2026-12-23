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

import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import com.toasttab.expediter.types.FieldAccessType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.ConstantDynamic
import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.containsExactlyInAnyOrder
import java.io.File

class BootstrapArgumentParserTest {
    private val bootstrap = Handle(
        Opcodes.H_INVOKESTATIC,
        "bootstrap/Bootstrap",
        "bootstrap",
        "(Ljava/lang/invoke/MethodHandles\$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;",
        false
    )

    /**
     * javac only passes method handles and method types to bootstrap methods,
     * so the class is generated to cover all kinds of bootstrap arguments.
     */
    private fun parse(vararg bootstrapArguments: Any) = TypeParsers.applicationType(
        ClassWriter(0).run {
            visit(Opcodes.V11, Opcodes.ACC_PUBLIC, "app/Generated", null, "java/lang/Object", null)

            visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "run", "()V", null, null).run {
                visitCode()
                visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;", bootstrap, *bootstrapArguments)
                visitInsn(Opcodes.POP)
                visitInsn(Opcodes.RETURN)
                visitMaxs(1, 0)
                visitEnd()
            }

            visitEnd()
            toByteArray()
        }.inputStream(),
        ClassfileSource(File("test.jar"), ClassfileSourceType.UNKNOWN)
    )

    @Test
    fun `field handles are recorded as field accesses`() {
        val type = parse(
            Handle(Opcodes.H_GETFIELD, "lib/Owner", "instanceField", "Llib/InstanceFieldType;", false),
            Handle(Opcodes.H_PUTFIELD, "lib/Owner", "writtenField", "I", false),
            Handle(Opcodes.H_GETSTATIC, "lib/StaticOwner", "staticField", "Llib/StaticFieldType;", false),
            Handle(Opcodes.H_PUTSTATIC, "lib/StaticOwner", "writtenStaticField", "I", false)
        )

        expectThat(type.memberAccess).containsExactlyInAnyOrder(
            MemberAccess.FieldAccess("lib/Owner", null, MemberSymbolicReference("instanceField", "Llib/InstanceFieldType;"), FieldAccessType.INSTANCE),
            MemberAccess.FieldAccess("lib/Owner", null, MemberSymbolicReference("writtenField", "I"), FieldAccessType.INSTANCE),
            MemberAccess.FieldAccess("lib/StaticOwner", null, MemberSymbolicReference("staticField", "Llib/StaticFieldType;"), FieldAccessType.STATIC),
            MemberAccess.FieldAccess("lib/StaticOwner", null, MemberSymbolicReference("writtenStaticField", "I"), FieldAccessType.STATIC)
        )

        expectThat(type.referencedTypes).contains("lib/Owner", "lib/InstanceFieldType", "lib/StaticOwner", "lib/StaticFieldType")
    }

    @Test
    fun `method handles of all kinds are recorded as method accesses`() {
        val type = parse(
            Handle(Opcodes.H_INVOKEVIRTUAL, "lib/Owner", "virtual", "()V", false),
            Handle(Opcodes.H_INVOKESTATIC, "lib/Owner", "static", "()V", false),
            Handle(Opcodes.H_INVOKESPECIAL, "lib/Owner", "special", "()V", false),
            Handle(Opcodes.H_NEWINVOKESPECIAL, "lib/Owner", "<init>", "()V", false),
            Handle(Opcodes.H_INVOKEINTERFACE, "lib/Interface", "iface", "(Llib/Arg;)V", true)
        )

        expectThat(type.memberAccess).containsExactlyInAnyOrder(
            MemberAccess.MethodAccess("lib/Owner", null, MemberSymbolicReference("virtual", "()V"), MethodAccessType.VIRTUAL),
            MemberAccess.MethodAccess("lib/Owner", null, MemberSymbolicReference("static", "()V"), MethodAccessType.STATIC),
            MemberAccess.MethodAccess("lib/Owner", null, MemberSymbolicReference("special", "()V"), MethodAccessType.SPECIAL),
            MemberAccess.MethodAccess("lib/Owner", null, MemberSymbolicReference("<init>", "()V"), MethodAccessType.SPECIAL),
            MemberAccess.MethodAccess("lib/Interface", null, MemberSymbolicReference("iface", "(Llib/Arg;)V"), MethodAccessType.INTERFACE)
        )

        expectThat(type.referencedTypes).contains("lib/Owner", "lib/Interface", "lib/Arg")
    }

    @Test
    fun `type arguments are recorded as referenced types`() {
        val type = parse(
            Type.getMethodType("(Llib/MethodTypeArg;)Llib/MethodTypeReturn;"),
            Type.getObjectType("lib/ClassArg"),
            "string",
            1
        )

        expectThat(type.referencedTypes).contains("lib/MethodTypeArg", "lib/MethodTypeReturn", "lib/ClassArg")
    }

    @Test
    fun `handles nested in dynamic constants are recorded`() {
        val type = parse(
            ConstantDynamic(
                "constant",
                "Ljava/lang/Object;",
                bootstrap,
                Handle(Opcodes.H_INVOKESTATIC, "lib/Nested", "nested", "()V", false)
            )
        )

        expectThat(type.memberAccess).containsExactlyInAnyOrder(
            MemberAccess.MethodAccess("lib/Nested", null, MemberSymbolicReference("nested", "()V"), MethodAccessType.STATIC)
        )
    }
}

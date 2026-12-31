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
import com.toasttab.expediter.types.ClassfileSourceType
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNotSameInstanceAs
import strikt.assertions.isSameInstanceAs
import java.io.File

class StringInternerTest {
    private val source = ClassfileSource(File("generated"), ClassfileSourceType.PROJECT)

    // a class that declares and calls toString
    private fun classFile(name: String) = ClassWriter(0).run {
        visit(Opcodes.V11, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null)

        visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null).run {
            visitCode()
            visitVarInsn(Opcodes.ALOAD, 0)
            visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false)
            visitInsn(Opcodes.ARETURN)
            visitMaxs(1, 1)
            visitEnd()
        }

        visitEnd()
        toByteArray()
    }

    private fun ApplicationType.strings() = listOf(
        descriptor.superName!!,
        descriptor.methods.single().requireRef.name,
        descriptor.methods.single().requireRef.signature,
        memberAccess.single().targetType,
        memberAccess.single().ref.name,
        memberAccess.single().ref.signature,
        referencedTypes.single { it == "java/lang/String" },
        referencedTypes.single { it == "java/lang/Object" },
        classMethodOwners.single()
    )

    @Test
    fun `equal strings are interned to the same instance`() {
        val interner = StringInterner()
        val first = interner.intern(String("java/lang/Object".toCharArray()))

        expectThat(interner.intern(String("java/lang/Object".toCharArray()))).isSameInstanceAs(first)
    }

    @Test
    fun `types parsed with the same interner share their strings`() {
        val interner = StringInterner()

        val a = TypeParsers.applicationType(classFile("app/A").inputStream(), source, interner).strings()
        val b = TypeParsers.applicationType(classFile("app/B").inputStream(), source, interner).strings()

        expectThat(a).isEqualTo(b)

        for ((x, y) in a.zip(b)) {
            expectThat(x).isSameInstanceAs(y)
        }

        // the supertype, the owner of the call and the referenced type are one string
        expectThat(a[0]).isSameInstanceAs(a[3]).isSameInstanceAs(a[7]).isSameInstanceAs(a[8])
    }

    @Test
    fun `types parsed without a shared interner do not share their strings`() {
        val a = TypeParsers.applicationType(classFile("app/A").inputStream(), source).strings()
        val b = TypeParsers.applicationType(classFile("app/B").inputStream(), source).strings()

        expectThat(a).isEqualTo(b)
        expectThat(a[0]).isNotSameInstanceAs(b[0])
    }
}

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
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import java.io.File

class ConstantParserTest {
    /**
     * javac does not load method types as constants, so the class is generated.
     */
    private fun parse(vararg constants: Any) = TypeParsers.applicationType(
        ClassWriter(0).run {
            visit(Opcodes.V11, Opcodes.ACC_PUBLIC, "app/Generated", null, null, null)

            visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "run", "()V", null, null).run {
                visitCode()

                for (constant in constants) {
                    visitLdcInsn(constant)
                    visitInsn(Opcodes.POP)
                }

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
    fun `method type constants are recorded as referenced types`() {
        expectThat(
            parse(Type.getMethodType("(Llib/Arg;[Llib/ArrayArg;I)Llib/Return;")).referencedTypes
        ).containsExactlyInAnyOrder("lib/Arg", "lib/ArrayArg", "lib/Return")
    }

    @Test
    fun `class constants are recorded as referenced types`() {
        expectThat(
            parse(Type.getObjectType("lib/Scalar"), Type.getType("[[Llib/Element;"), "string", 1).referencedTypes
        ).containsExactlyInAnyOrder("lib/Scalar", "lib/Element")
    }
}

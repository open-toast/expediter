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

package com.toasttab.expediter.test

import com.toasttab.expediter.Expediter
import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.provider.ClasspathApplicationTypesProvider
import com.toasttab.expediter.provider.JvmTypeProvider
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import com.toasttab.expediter.types.FieldAccessType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEqualTo
import strikt.assertions.isNotEmpty
import java.io.File

/**
 * We emulate a scenario where this project is compiled against lib1 + base but is only shipped with lib2.
 */
class ExpediterIntegrationTest {
    @Test
    fun integrate() {
        val testClasspath = System.getProperty("test-classpath").split(':').map { File(it) }
        val lib2Jar = testClasspath.first { it.name.matches(Regex("lib2-.*test-fixtures.jar")) }.name
        val scanner = ClasspathApplicationTypesProvider(
            testClasspath.map { ClassfileSource(it, ClassfileSourceType.UNKNOWN) }
        )
        val issues = JvmTypeProvider.forCurrentJvm().use { platform ->
            Expediter(Ignore.NOTHING, scanner, platform).findIssues()
        }

        expectThat(issues).containsExactlyInAnyOrder(
            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/MissingMemberCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    null,
                    MemberSymbolicReference("voidToNonVoidReturnType", "(Ljava/lang/String;)V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/MethodReferenceCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    null,
                    MemberSymbolicReference("voidToNonVoidReturnType", "(Ljava/lang/String;)V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.AccessInstanceMemberStatically(
                "com/toasttab/expediter/test/caller/MethodReferenceCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChange",
                    MemberSymbolicReference("staticToInstance", "()V"),
                    MethodAccessType.STATIC
                )
            ),

            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/InheritanceCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/FinalizedSuperclass",
                    null,
                    MemberSymbolicReference("movedToGrandparent", "()V"),
                    MethodAccessType.SPECIAL
                )
            ),

            Issue.AccessInstanceMemberStatically(
                "com/toasttab/expediter/test/caller/StaticMismatchCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChange",
                    MemberSymbolicReference("staticToInstance", "()V"),
                    MethodAccessType.STATIC
                )
            ),

            Issue.AccessInaccessibleMember(
                "com/toasttab/expediter/test/caller/AccessPermissionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChange",
                    MemberSymbolicReference("publicToPrivate", "(I)V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.AccessInaccessibleMember(
                "com/toasttab/expediter/test/caller/AccessPermissionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChange",
                    MemberSymbolicReference("publicToPackagePrivate", "(J)V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.AccessInaccessibleMember(
                "com/toasttab/expediter/test/caller/AccessPermissionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/FieldAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChange",
                    MemberSymbolicReference("publicToProtected", "(F)V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/MissingMemberCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/FieldAccessChange",
                    null,
                    MemberSymbolicReference("typeChangedField", "Ljava/lang/String;"),
                    FieldAccessType.INSTANCE
                )
            ),

            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/MissingMemberCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/EnumValueChange",
                    null,
                    MemberSymbolicReference("REMOVED", "Lcom/toasttab/expediter/test/EnumValueChange;"),
                    FieldAccessType.STATIC
                )
            ),

            Issue.AccessInstanceMemberStatically(
                "com/toasttab/expediter/test/caller/StaticMismatchCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/FieldAccessChange",
                    "com/toasttab/expediter/test/FieldAccessChange",
                    MemberSymbolicReference("staticToInstanceField", "I"),
                    FieldAccessType.STATIC
                )
            ),

            Issue.AccessStaticMemberNonStatically(
                "com/toasttab/expediter/test/caller/StaticMismatchCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/FieldAccessChange",
                    "com/toasttab/expediter/test/FieldAccessChange",
                    MemberSymbolicReference("instanceToStaticField", "I"),
                    FieldAccessType.INSTANCE
                )
            ),

            Issue.AccessInaccessibleMember(
                "com/toasttab/expediter/test/caller/AccessPermissionCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/FieldAccessChange",
                    "com/toasttab/expediter/test/FieldAccessChange",
                    MemberSymbolicReference("publicToPrivateField", "I"),
                    FieldAccessType.INSTANCE
                )
            ),

            Issue.AccessInaccessibleMember(
                "com/toasttab/expediter/test/caller/AccessPermissionCaller",
                MemberAccess.FieldAccess(
                    "com/toasttab/expediter/test/MethodAccessChange",
                    "com/toasttab/expediter/test/MethodAccessChangeParent",
                    MemberSymbolicReference("publicToPackagePrivateField", "I"),
                    FieldAccessType.INSTANCE
                )
            ),

            Issue.VirtualCallToInterface(
                "com/toasttab/expediter/test/caller/TypeConversionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/ClassToInterface",
                    "com/toasttab/expediter/test/ClassToInterface",
                    MemberSymbolicReference("formerlyClassMethod", "()V"),
                    MethodAccessType.VIRTUAL
                )
            ),

            Issue.VirtualCallToInterface(
                "com/toasttab/expediter/test/caller/TypeConversionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/ClassToInterface",
                    "com/toasttab/expediter/test/ClassToInterface",
                    MemberSymbolicReference("formerlyClassStaticMethod", "()V"),
                    MethodAccessType.STATIC
                )
            ),

            Issue.InterfaceCallToClass(
                "com/toasttab/expediter/test/caller/TypeConversionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/InterfaceToClass",
                    "com/toasttab/expediter/test/InterfaceToClass",
                    MemberSymbolicReference("formerlyInterfaceStaticMethod", "()V"),
                    MethodAccessType.STATIC
                )
            ),

            Issue.InterfaceCallToClass(
                "com/toasttab/expediter/test/caller/TypeConversionCaller",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/InterfaceToClass",
                    "com/toasttab/expediter/test/InterfaceToClass",
                    MemberSymbolicReference("formerlyInterfaceMethod", "()V"),
                    MethodAccessType.INTERFACE
                )
            ),

            Issue.ApplicationSuperclassIsInterface(
                "com/toasttab/expediter/test/caller/ExtendsClassConvertedToInterface",
                "com/toasttab/expediter/test/ClassToInterface"
            ),

            // the implicit call to the constructor of the former superclass
            Issue.MissingMember(
                "com/toasttab/expediter/test/caller/ExtendsClassConvertedToInterface",
                MemberAccess.MethodAccess(
                    "com/toasttab/expediter/test/ClassToInterface",
                    null,
                    MemberSymbolicReference("<init>", "()V"),
                    MethodAccessType.SPECIAL
                )
            ),

            Issue.ApplicationSuperInterfaceIsClass(
                "com/toasttab/expediter/test/caller/ImplementsInterfaceConvertedToClass",
                "com/toasttab/expediter/test/InterfaceToClass"
            ),

            Issue.MissingApplicationSuperType(
                "com/toasttab/expediter/test/ImplementsRemovedInterface",
                setOf("com/toasttab/expediter/test/RemovedSuperInterface")
            ),

            Issue.DuplicateType(
                "com/toasttab/expediter/test/DuplicateClass",
                listOf("testFixtures", lib2Jar)
            ),

            Issue.FinalApplicationSuperType(
                "com/toasttab/expediter/test/caller/InheritanceCaller",
                setOf("com/toasttab/expediter/test/FinalizedSuperclass")
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedClass"
            ),

            Issue.MissingApplicationSuperType(
                "com/toasttab/expediter/test/caller/ExtendsRemovedClass",
                setOf("com/toasttab/expediter/test/RemovedClass")
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedException"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/TypeConstantCaller",
                "com/toasttab/expediter/test/RemovedClassLiteral"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/TypeConstantCaller",
                "com/toasttab/expediter/test/RemovedArrayClassLiteral"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/TypeConstantCaller",
                "com/toasttab/expediter/test/RemovedMultiArrayElement"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedParamType"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedInstanceofTarget"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedCastTarget"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/MethodAccessChange",
                "com/toasttab/expediter/test/RemovedParamType"
            ),

            Issue.MissingType(
                "com/toasttab/expediter/test/caller/MissingTypeCaller",
                "com/toasttab/expediter/test/RemovedFunctionalInterface"
            ),

            // reported once, by the name of the element type, rather than as `[Lcom/toasttab/expediter/test/RemovedArrayElement;`
            Issue.MissingType(
                "com/toasttab/expediter/test/caller/ArrayMethodCaller",
                "com/toasttab/expediter/test/RemovedArrayElement"
            )
        )
    }

    @Test
    fun `issues do not depend on the parallelism`() {
        val sources = System.getProperty("test-classpath").split(':').map { ClassfileSource(File(it), ClassfileSourceType.UNKNOWN) }

        fun issues(parallelism: Int) = JvmTypeProvider.forCurrentJvm().use { platform ->
            Expediter(Ignore.NOTHING, ClasspathApplicationTypesProvider(sources, parallelism), platform).findIssues(parallelism)
        }

        val sequential = issues(1)

        expectThat(sequential).isNotEmpty()
        expectThat(issues(4)).isEqualTo(sequential)
        expectThat(issues(64)).isEqualTo(sequential)
    }
}

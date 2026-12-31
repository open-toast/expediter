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

package com.toasttab.expediter

import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import java.io.File

class CircularHierarchyTest {
    private fun descriptor(name: String, superName: String?) = TypeDescriptor {
        this.name = name
        this.superName = superName
        protection = AccessProtection.PUBLIC
        flavor = TypeFlavor.CLASS
        extensibility = TypeExtensibility.NOT_FINAL
    }

    private fun appType(name: String, superName: String, vararg referencedTypes: String) = ApplicationType(
        descriptor(name, superName),
        emptySet(),
        referencedTypes.toSet(),
        ClassfileSource(File("test.jar"), ClassfileSourceType.UNKNOWN)
    )

    private fun findIssues(vararg types: ApplicationType) = Expediter(
        Ignore.NOTHING,
        ApplicationTypeContainer.create(types.toList()),
        InMemoryPlatformTypeProvider(listOf(descriptor("java/lang/Object", null))),
        RootSelector.All
    ).findIssues()

    @Test
    fun `circular hierarchy is reported instead of overflowing the stack`() {
        val issues = findIssues(
            appType("lib/A", "lib/B"),
            appType("lib/B", "lib/A"),
            appType("app/ExtendsA", "lib/A"),
            appType("app/RefersToA", "java/lang/Object", "lib/A")
        )

        expectThat(issues).containsExactlyInAnyOrder(
            Issue.CircularApplicationSuperType("lib/A", setOf("lib/A")),
            Issue.CircularApplicationSuperType("lib/B", setOf("lib/A")),
            Issue.CircularApplicationSuperType("app/ExtendsA", setOf("lib/A"))
        )
    }

    @Test
    fun `circular hierarchies are reported the same way regardless of the parallelism`() {
        // many cycles, each of which is reached from both of its ends
        val types = (1..200).flatMap { i ->
            listOf(
                appType("lib/A$i", "lib/B$i"),
                appType("lib/B$i", "lib/A$i"),
                appType("app/ExtendsA$i", "lib/A$i", "lib/B$i"),
                appType("app/ExtendsB$i", "lib/B$i", "lib/A$i")
            )
        }

        fun issues(parallelism: Int) = Expediter(
            Ignore.NOTHING,
            ApplicationTypeContainer.create(types),
            InMemoryPlatformTypeProvider(listOf(descriptor("java/lang/Object", null))),
            RootSelector.All
        ).findIssues(parallelism)

        val sequential = issues(1)

        repeat(20) {
            expectThat(issues(8)).isEqualTo(sequential)
        }
    }

    @Test
    fun `type that extends itself is reported`() {
        expectThat(findIssues(appType("lib/A", "lib/A"))).containsExactlyInAnyOrder(
            Issue.CircularApplicationSuperType("lib/A", setOf("lib/A"))
        )
    }

    @Test
    fun `circular platform hierarchy is not reported against its callers`() {
        val caller = ApplicationType(
            descriptor("app/Caller", "java/lang/Object"),
            setOf(
                MemberAccess.MethodAccess(
                    "platform/A",
                    null,
                    MemberSymbolicReference("run", "()V"),
                    MethodAccessType.VIRTUAL
                )
            ),
            setOf("platform/A"),
            ClassfileSource(File("test.jar"), ClassfileSourceType.UNKNOWN)
        )

        val issues = Expediter(
            Ignore.NOTHING,
            ApplicationTypeContainer.create(listOf(caller)),
            InMemoryPlatformTypeProvider(
                listOf(
                    descriptor("java/lang/Object", null),
                    descriptor("platform/A", "platform/B"),
                    descriptor("platform/B", "platform/A")
                )
            ),
            RootSelector.All
        ).findIssues()

        expectThat(issues).isEmpty()
    }
}

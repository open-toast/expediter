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
import com.toasttab.expediter.provider.PlatformTypeProvider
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
import strikt.assertions.isEqualTo
import java.io.File

class PlatformLookupCacheTest {
    private class CountingProvider : PlatformTypeProvider {
        val lookups: MutableMap<String, Int> = hashMapOf()

        override fun lookupPlatformType(name: String): TypeDescriptor? {
            lookups.merge(name, 1, Int::plus)

            return if (name == "java/lang/Object") descriptor(name, null) else null
        }
    }

    private fun caller(name: String) = ApplicationType(
        descriptor(name, "java/lang/Object"),
        setOf(
            MemberAccess.MethodAccess("lib/Missing", null, MemberSymbolicReference("a", "()V"), MethodAccessType.VIRTUAL),
            MemberAccess.MethodAccess("lib/Missing", null, MemberSymbolicReference("b", "()V"), MethodAccessType.VIRTUAL)
        ),
        setOf("lib/Missing"),
        ClassfileSource(File("test.jar"), ClassfileSourceType.UNKNOWN)
    )

    @Test
    fun `each platform type is looked up once, whether or not it exists`() {
        val provider = CountingProvider()

        val issues = Expediter(
            Ignore.NOTHING,
            ApplicationTypeContainer.create(listOf(caller("app/A"), caller("app/B"))),
            provider,
            RootSelector.All
        ).findIssues()

        expectThat(issues).containsExactlyInAnyOrder(
            Issue.MissingType("app/A", "lib/Missing"),
            Issue.MissingType("app/B", "lib/Missing")
        )

        // application types are looked up as well, because a platform type of the same name would take precedence
        expectThat(provider.lookups.toMap()).isEqualTo(
            mapOf("java/lang/Object" to 1, "lib/Missing" to 1, "app/A" to 1, "app/B" to 1)
        )
    }
}

private fun descriptor(name: String, superName: String?) = TypeDescriptor {
    this.name = name
    this.superName = superName
    protection = AccessProtection.PUBLIC
    flavor = TypeFlavor.CLASS
    extensibility = TypeExtensibility.NOT_FINAL
}

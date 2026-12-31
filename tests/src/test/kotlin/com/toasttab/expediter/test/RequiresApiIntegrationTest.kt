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
import com.toasttab.expediter.provider.PlatformTypeLayers
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.provider.VersionedPlatformTypeLayers
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import java.io.File

class RequiresApiIntegrationTest {
    private val pkg = "com/toasttab/expediter/test/requiresapi"

    private val appTypes by lazy {
        val fixtures = System.getProperty("test-classpath").split(':').map { File(it) }.last()

        ApplicationTypeContainer.create(
            ClasspathApplicationTypesProvider(listOf(ClassfileSource(fixtures, ClassfileSourceType.UNKNOWN)))
                .types()
                .filter { it.name.startsWith("$pkg/") }
        )
    }

    /**
     * A platform that gains `java.time` in version 26, like Android does.
     */
    private fun platform(jvm: PlatformTypeProvider, version: Int) = object : PlatformTypeProvider {
        override fun lookupPlatformType(name: String) =
            if (version < 26 && name.startsWith("java/time/")) null else jvm.lookupPlatformType(name)
    }

    private fun missingInstant(caller: String) = Issue.MissingType("$pkg/$caller", "java/time/Instant")

    private fun missingDuration(caller: String) = Issue.MissingType("$pkg/$caller", "java/time/Duration")

    @Test
    fun `code that requires a later version of the platform is checked against that version`() {
        val issues = JvmTypeProvider.forCurrentJvm().use { jvm ->
            Expediter(
                Ignore.NOTHING,
                appTypes,
                VersionedPlatformTypeLayers(21, listOf(21, 23, 26, 30)) { PlatformTypeLayers(platform(jvm, it)) }
            ).findIssues()
        }

        expectThat(issues).containsExactlyInAnyOrder(
            missingInstant("UnguardedMethod"),
            missingInstant("InsufficientlyGuardedMethod"),
            missingInstant("UnguardedLambda"),
            missingInstant("UnguardedLocalClass$1")
        )
    }

    @Test
    fun `all code is checked against the only version of an unversioned platform`() {
        val issues = JvmTypeProvider.forCurrentJvm().use { jvm ->
            Expediter(Ignore.NOTHING, appTypes, PlatformTypeLayers(platform(jvm, 21)), RootSelector.All).findIssues()
        }

        expectThat(issues).containsExactlyInAnyOrder(
            missingInstant("GuardedMethod"),
            missingInstant("UnguardedMethod"),
            missingInstant("InsufficientlyGuardedMethod"),
            missingInstant("GuardedClass"),
            missingDuration("GuardedClass"),
            missingInstant("GuardedClass$1"),
            missingDuration("GuardedClass\$Nested"),
            missingInstant("GuardedClass\$Nested\$Deeper"),
            missingInstant("GuardedLambda"),
            missingInstant("UnguardedLambda"),
            missingInstant("GuardedLocalClass$1"),
            missingInstant("UnguardedLocalClass$1"),
            missingInstant("GuardedField")
        )
    }
}

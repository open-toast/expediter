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
import protokt.v1.toasttab.expediter.v1.AccessDeclaration
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.isEmpty
import java.io.File

class PlatformPrecedenceTest {
    private fun method(name: String) = MemberDescriptor {
        ref = SymbolicReference {
            this.name = name
            signature = "()V"
        }
        protection = AccessProtection.PUBLIC
        declaration = AccessDeclaration.INSTANCE
    }

    private fun descriptor(name: String, superName: String?, vararg methods: String) = TypeDescriptor {
        this.name = name
        this.superName = superName
        this.methods = methods.map(::method)
        protection = AccessProtection.PUBLIC
        flavor = TypeFlavor.CLASS
        extensibility = TypeExtensibility.NOT_FINAL
    }

    private fun appType(descriptor: TypeDescriptor, vararg calls: MemberAccess) = ApplicationType(
        descriptor,
        calls.toSet(),
        calls.map { it.targetType }.toSet(),
        ClassfileSource(File("test.jar"), ClassfileSourceType.UNKNOWN)
    )

    private fun call(target: String, method: String) =
        MemberAccess.MethodAccess(target, null, MemberSymbolicReference(method, "()V"), MethodAccessType.VIRTUAL)

    private val objectDescriptor = descriptor("java/lang/Object", null)

    private fun findIssues(platform: List<TypeDescriptor>, vararg types: ApplicationType) = Expediter(
        Ignore.NOTHING,
        ApplicationTypeContainer.create(types.toList()),
        InMemoryPlatformTypeProvider(platform + objectDescriptor),
        RootSelector.All
    ).findIssues()

    @Test
    fun `platform type shadows a bundled application type of the same name`() {
        val newMethod = call("org/json/JSONObject", "addedInNewerVersion")

        val issues = findIssues(
            listOf(descriptor("org/json/JSONObject", "java/lang/Object", "old")),
            appType(descriptor("org/json/JSONObject", "java/lang/Object", "old", "addedInNewerVersion")),
            appType(descriptor("app/Caller", "java/lang/Object"), newMethod, call("org/json/JSONObject", "old"))
        )

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }

    @Test
    fun `application type is used when the platform does not provide it`() {
        val issues = findIssues(
            emptyList(),
            appType(descriptor("org/json/JSONObject", "java/lang/Object", "addedInNewerVersion")),
            appType(descriptor("app/Caller", "java/lang/Object"), call("org/json/JSONObject", "addedInNewerVersion"))
        )

        expectThat(issues).isEmpty()
    }

    @Test
    fun `shadowed application type is still inspected with its own hierarchy`() {
        val issues = findIssues(
            listOf(descriptor("org/json/JSONObject", "java/lang/Object", "old")),
            appType(descriptor("org/json/JSONObject", "org/json/MissingBase", "old")),
            appType(descriptor("app/Caller", "java/lang/Object"), call("org/json/JSONObject", "old"))
        )

        // the caller resolves the complete platform type, while the bundled copy is reported for its own broken hierarchy
        expectThat(issues).containsExactly(
            Issue.MissingApplicationSuperType("org/json/JSONObject", setOf("org/json/MissingBase"))
        )
    }

    @Test
    fun `shadowed application type that indirectly extends the platform type of the same name is not circular`() {
        val issues = findIssues(
            listOf(descriptor("org/json/JSONObject", "java/lang/Object", "old")),
            appType(descriptor("org/json/JSONObject", "lib/Base", "old")),
            // resolves to the platform type and not to the bundled copy
            appType(descriptor("lib/Base", "org/json/JSONObject"))
        )

        expectThat(issues).isEmpty()
    }
}

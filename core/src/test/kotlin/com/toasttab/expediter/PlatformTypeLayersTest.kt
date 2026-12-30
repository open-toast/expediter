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
import com.toasttab.expediter.provider.ApplicationTypesProvider
import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import com.toasttab.expediter.provider.PlatformTypeLayers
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

class PlatformTypeLayersTest {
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

    private fun findIssues(
        boot: List<TypeDescriptor> = emptyList(),
        hidden: List<TypeDescriptor> = emptyList(),
        provided: List<TypeDescriptor> = emptyList(),
        application: List<ApplicationType>
    ) = Expediter(
        Ignore.NOTHING,
        ApplicationTypeContainer.create(application),
        PlatformTypeLayers(
            boot = InMemoryPlatformTypeProvider(boot + objectDescriptor),
            hidden = InMemoryPlatformTypeProvider(hidden),
            provided = InMemoryPlatformTypeProvider(provided)
        ),
        RootSelector.All
    ).findIssues()

    private val hex = "org/apache/commons/codec/binary/Hex"

    @Test
    fun `boot type takes precedence over a provided type of the same name`() {
        val newMethod = call("org/json/JSONObject", "addedInNewerVersion")

        val issues = findIssues(
            boot = listOf(descriptor("org/json/JSONObject", "java/lang/Object", "old")),
            provided = listOf(descriptor("org/json/JSONObject", "java/lang/Object", "old", "addedInNewerVersion")),
            application = listOf(appType(descriptor("app/Caller", "java/lang/Object"), newMethod))
        )

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }

    @Test
    fun `provided type takes precedence over an application type of the same name`() {
        val newMethod = call("javax/servlet/Servlet", "addedInNewerVersion")

        val issues = findIssues(
            provided = listOf(descriptor("javax/servlet/Servlet", "java/lang/Object", "old")),
            application = listOf(
                appType(descriptor("javax/servlet/Servlet", "java/lang/Object", "old", "addedInNewerVersion")),
                appType(descriptor("app/Caller", "java/lang/Object"), newMethod)
            )
        )

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }

    @Test
    fun `provided type satisfies a reference`() {
        val issues = findIssues(
            provided = listOf(descriptor("javax/servlet/Servlet", "java/lang/Object", "service")),
            application = listOf(appType(descriptor("app/Caller", "java/lang/Object"), call("javax/servlet/Servlet", "service")))
        )

        expectThat(issues).isEmpty()
    }

    @Test
    fun `hidden type takes precedence over an application type of the same name`() {
        val newMethod = call(hex, "encodeHexString")

        val issues = findIssues(
            hidden = listOf(descriptor(hex, "java/lang/Object", "encodeHex")),
            application = listOf(
                appType(descriptor(hex, "java/lang/Object", "encodeHex", "encodeHexString")),
                appType(descriptor("app/Caller", "java/lang/Object"), newMethod, call(hex, "encodeHex"))
            )
        )

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }

    @Test
    fun `hidden type takes precedence over a provided type of the same name`() {
        val newMethod = call(hex, "encodeHexString")

        val issues = findIssues(
            hidden = listOf(descriptor(hex, "java/lang/Object", "encodeHex")),
            provided = listOf(descriptor(hex, "java/lang/Object", "encodeHex", "encodeHexString")),
            application = listOf(appType(descriptor("app/Caller", "java/lang/Object"), newMethod))
        )

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }

    @Test
    fun `hidden type does not satisfy a reference on its own`() {
        val issues = findIssues(
            hidden = listOf(descriptor(hex, "java/lang/Object", "encodeHex")),
            application = listOf(appType(descriptor("app/Caller", "java/lang/Object"), call(hex, "encodeHex")))
        )

        expectThat(issues).containsExactly(Issue.MissingType("app/Caller", hex))
    }

    @Test
    fun `supertypes of a hidden type are resolved on the boot classpath`() {
        val issues = findIssues(
            hidden = listOf(
                descriptor(hex, "org/apache/commons/codec/Base", "encodeHex"),
                // not bundled with the application, but visible to the boot class loader
                descriptor("org/apache/commons/codec/Base", "java/lang/Object", "inherited")
            ),
            application = listOf(
                appType(descriptor(hex, "java/lang/Object", "encodeHex")),
                appType(descriptor("app/Caller", "java/lang/Object"), call(hex, "inherited"))
            )
        )

        expectThat(issues).isEmpty()
    }

    @Test
    fun `application types that are only reachable via a shadowed type are not inspected`() {
        val issues = Expediter(
            Ignore.NOTHING,
            ApplicationTypeContainer.create(
                listOf(
                    ApplicationType(
                        descriptor("app/Caller", "java/lang/Object"),
                        setOf(call(hex, "encodeHex")),
                        setOf(hex),
                        ClassfileSource(File("classes"), ClassfileSourceType.PROJECT)
                    ),
                    // the bundled copy and what only it refers to are never loaded
                    appType(descriptor(hex, "java/lang/Object", "encodeHex"), call("org/apache/commons/codec/Helper", "help")),
                    appType(descriptor("org/apache/commons/codec/Helper", "java/lang/Object", "help"), call("missing/Type", "f"))
                )
            ),
            PlatformTypeLayers(
                boot = InMemoryPlatformTypeProvider(listOf(objectDescriptor)),
                hidden = InMemoryPlatformTypeProvider(listOf(descriptor(hex, "java/lang/Object", "encodeHex")))
            ),
            RootSelector.ProjectClasses
        ).findIssues()

        expectThat(issues).isEmpty()
    }

    @Test
    fun `application types can come from a provider`() {
        val newMethod = call("javax/servlet/Servlet", "addedInNewerVersion")

        val issues = Expediter(
            Ignore.NOTHING,
            object : ApplicationTypesProvider {
                override fun types() = listOf(appType(descriptor("app/Caller", "java/lang/Object"), newMethod))
            },
            PlatformTypeLayers(
                boot = InMemoryPlatformTypeProvider(listOf(objectDescriptor)),
                provided = InMemoryPlatformTypeProvider(listOf(descriptor("javax/servlet/Servlet", "java/lang/Object", "old")))
            )
        ).findIssues()

        expectThat(issues).containsExactly(Issue.MissingMember("app/Caller", newMethod))
    }
}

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

package com.toasttab.expediter.provider

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import protokt.v1.toasttab.expediter.v1.AccessDeclaration
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import protokt.v1.toasttab.expediter.v1.VersionRange
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.hasSize
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

class TypeDescriptorCompactorTest {
    private fun method(name: String, declaration: AccessDeclaration = AccessDeclaration.INSTANCE) = MemberDescriptor {
        ref = SymbolicReference {
            this.name = name
            signature = "()V"
        }
        protection = AccessProtection.PUBLIC
        this.declaration = declaration
    }

    private fun type(
        name: String,
        vararg methods: MemberDescriptor,
        superName: String? = "java/lang/Object",
        interfaces: List<String> = emptyList(),
        extensibility: TypeExtensibility = TypeExtensibility.NOT_FINAL
    ) = TypeDescriptor {
        this.name = name
        this.superName = superName
        this.interfaces = interfaces
        this.methods = methods.toList()
        protection = AccessProtection.PUBLIC
        flavor = TypeFlavor.CLASS
        this.extensibility = extensibility
    }

    private fun range(first: Int, last: Int) = VersionRange {
        this.first = first
        this.last = last
    }

    private val obj = type("java/lang/Object", superName = null)

    private val versions = mapOf(
        19 to listOf(
            obj,
            type("a/Stable", method("stable")),
            type("a/Growing", method("old"), method("removed"), method("flipped", AccessDeclaration.STATIC)),
            type("a/Removed", method("m")),
            type("a/Reshaped", method("m"))
        ),
        // version 20 is deliberately not described
        21 to listOf(
            obj,
            type("a/Stable", method("stable")),
            type("a/Growing", method("old"), method("removed"), method("flipped", AccessDeclaration.STATIC), method("added")),
            type("a/Reshaped", method("m"), interfaces = listOf("java/lang/AutoCloseable")),
            type("a/Added", method("m")),
            type("a/Returning", method("m"))
        ),
        22 to listOf(
            obj,
            type("a/Stable", method("stable")),
            type("a/Growing", method("old"), method("flipped"), method("added")),
            type("a/Reshaped", method("m"), interfaces = listOf("java/lang/AutoCloseable"), extensibility = TypeExtensibility.FINAL),
            type("a/Added", method("m"))
        ),
        23 to listOf(
            obj,
            type("a/Stable", method("stable")),
            type("a/Growing", method("old"), method("flipped"), method("added"), method("removed")),
            type("a/Reshaped", method("m"), interfaces = listOf("java/lang/AutoCloseable"), extensibility = TypeExtensibility.FINAL),
            type("a/Added", method("m"), method("latest")),
            type("a/Returning", method("m"))
        )
    )

    private val compacted = TypeDescriptorCompactor.compact("test", versions)

    private fun compactedType(name: String) = compacted.types.single { it.name == name }

    // members are compared regardless of their order, which is not preserved
    private fun List<TypeDescriptor>.normalized() = sortedBy { it.name }.map { type ->
        type.copy { methods = type.methods.sortedBy { it.requireRef.name } }
    }

    @Test
    fun `every version is restored from the compacted descriptors`() {
        for ((version, types) in versions) {
            expectThat(compacted.atVersion(version).types.normalized()).isEqualTo(types.normalized())
        }
    }

    @Test
    fun `compacted descriptors survive serialization`() {
        val deserialized = TypeDescriptors.deserialize(compacted.serialize())

        for ((version, types) in versions) {
            expectThat(deserialized.atVersion(version).types.normalized()).isEqualTo(types.normalized())
        }
    }

    @Test
    fun `lists the described versions`() {
        expectThat(compacted.versions).containsExactly(19, 21, 22, 23)
    }

    @Test
    fun `what is the same in every version is described once and without versions`() {
        expectThat(compactedType("a/Stable")).isEqualTo(type("a/Stable", method("stable")))
    }

    @Test
    fun `types are versioned`() {
        expectThat(compactedType("a/Removed").versions).containsExactly(range(0, 19))
        expectThat(compactedType("a/Added").versions).containsExactly(range(21, 0))
        expectThat(compactedType("a/Returning").versions).containsExactly(range(21, 21), range(23, 0))
    }

    @Test
    fun `members are versioned within the versions of their type`() {
        val growing = compactedType("a/Growing").methods.associate { (it.requireRef.name to it.declaration) to it.versions }

        expectThat(growing).isEqualTo(
            mapOf(
                ("old" to AccessDeclaration.INSTANCE) to emptyList(),
                ("removed" to AccessDeclaration.INSTANCE) to listOf(range(0, 21), range(23, 0)),
                ("flipped" to AccessDeclaration.STATIC) to listOf(range(0, 21)),
                ("flipped" to AccessDeclaration.INSTANCE) to listOf(range(22, 0)),
                ("added" to AccessDeclaration.INSTANCE) to listOf(range(21, 0))
            )
        )

        // the type itself only exists from version 21, so a member that is in all of its versions is not versioned
        expectThat(compactedType("a/Added").methods.map { it.requireRef.name to it.versions }).containsExactly(
            "m" to emptyList(),
            "latest" to listOf(range(23, 0))
        )
    }

    @Test
    fun `a type is described as of its latest version and its earlier shapes are variants`() {
        val reshaped = compactedType("a/Reshaped")

        expectThat(reshaped) {
            get { interfaces }.containsExactly("java/lang/AutoCloseable")
            get { extensibility }.isEqualTo(TypeExtensibility.FINAL)
            get { variants }.hasSize(2)
            get { methods.single().versions }.isEmpty()
        }

        expectThat(reshaped.variants[0]) {
            get { versions }.containsExactly(range(0, 19))
            get { interfaces }.isEmpty()
            get { extensibility }.isEqualTo(TypeExtensibility.NOT_FINAL)
        }

        expectThat(reshaped.variants[1]) {
            get { versions }.containsExactly(range(21, 21))
            get { interfaces }.containsExactly("java/lang/AutoCloseable")
            get { extensibility }.isEqualTo(TypeExtensibility.NOT_FINAL)
        }
    }

    @Test
    fun `provides the types of each version`() {
        val provider = VersionedTypeDescriptors(compacted)

        expectThat(provider.versions).containsExactly(19, 21, 22, 23)
        expectThat(provider.forVersion(19).lookupPlatformType("a/Added")).isNull()
        expectThat(provider.forVersion(21).lookupPlatformType("a/Added")).isEqualTo(type("a/Added", method("m")))
        expectThat(provider.forVersion(23).lookupPlatformType("a/Added")).isEqualTo(type("a/Added", method("m"), method("latest")))
    }

    @Test
    fun `does not provide the types of a version that is not described`() {
        val provider = VersionedTypeDescriptors(compacted)

        assertThrows<IllegalArgumentException> { provider.forVersion(20) }
        assertThrows<IllegalArgumentException> { provider.forVersion(24) }
    }

    @Test
    fun `unversioned descriptors are not versioned`() {
        assertThrows<IllegalArgumentException> {
            VersionedTypeDescriptors(
                TypeDescriptors {
                    description = "unversioned"
                    types = listOf(obj)
                }
            )
        }
    }
}

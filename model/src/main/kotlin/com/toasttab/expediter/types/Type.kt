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

package com.toasttab.expediter.types

import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptor

interface IdentifiesType {
    val name: String
}

sealed interface Type : IdentifiesType {
    val descriptor: TypeDescriptor

    override val name: String get() = descriptor.name
}

/**
 * Represents declared properties of a type and all fields / methods that type's code accesses / invokes.
 */
class ApplicationType(
    override val descriptor: TypeDescriptor,
    val memberAccess: Set<MemberAccess>,
    val referencedTypes: Set<String>,
    val source: ClassfileSource,
    /**
     * Types whose methods are invoked via interface method references, i.e. the types that the code expects to be interfaces.
     */
    val interfaceMethodOwners: Set<String> = emptySet(),
    /**
     * Types whose methods are invoked via class method references, i.e. the types that the code expects to be classes.
     */
    val classMethodOwners: Set<String> = emptySet(),
    /**
     * The versions of the platform that the type and its members declare to require, e.g. with `@RequiresApi`.
     */
    val versionRequirements: VersionRequirements = VersionRequirements.NONE
) : Type {
    override fun toString() = "ApplicationType[$name]"
}

class PlatformType(
    override val descriptor: TypeDescriptor
) : Type

val TypeDescriptor.members: Sequence<MemberDescriptor> get() = fields.asSequence() + methods.asSequence()

/**
 * The versions of the platform, e.g. Android API levels, that an application type and its members declare to require.
 * The code that requires a version only runs on that version or later.
 */
class VersionRequirements(
    /**
     * The version that the type itself declares to require.
     */
    val type: Int? = null,
    /**
     * The type that lexically encloses this type, if any. A nested type requires what its enclosing type requires.
     */
    val enclosingType: String? = null,
    /**
     * The method of [enclosingType] that this type is declared in, if this is a local or an anonymous type.
     */
    val enclosingMethod: MemberSymbolicReference? = null,
    /**
     * The versions that the methods and fields of the type require, on top of what the type requires.
     */
    val members: Map<MemberSymbolicReference, Int> = emptyMap(),
    /**
     * The references that the type makes, split up by the version that the referring member requires.
     * Empty if no member requires a version, in which case [ApplicationType.memberAccess]
     * and [ApplicationType.referencedTypes] are the only scope.
     */
    val scopes: List<VersionScope> = emptyList()
) {
    companion object {
        val NONE = VersionRequirements()
    }
}

/**
 * The references made by the members of a type that require the same version of the platform.
 */
class VersionScope(
    /**
     * The version that the members require, or `null` for the members that do not require any.
     */
    val version: Int?,
    val memberAccess: Set<MemberAccess>,
    val referencedTypes: Set<String>
)

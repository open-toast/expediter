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

import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import protokt.v1.toasttab.expediter.v1.VersionRange

/**
 * A platform that is described in several of its versions, e.g. Android at each API level.
 */
interface VersionedPlatformTypeProvider {
    /**
     * The described versions, in ascending order.
     */
    val versions: List<Int>

    /**
     * @return the types of the platform as of [version], which must be one of [versions]
     */
    fun forVersion(version: Int): PlatformTypeProvider
}

/**
 * Type descriptors that carry version metadata, i.e. describe every version of the platform at once.
 */
class VersionedTypeDescriptors(descriptors: TypeDescriptors) : VersionedPlatformTypeProvider {
    init {
        require(descriptors.versions.isNotEmpty()) { "${descriptors.description} is not versioned" }
    }

    val description: String = descriptors.description

    override val versions: List<Int> = descriptors.versions.sorted()

    private val types = descriptors.types.associateBy { it.name }

    override fun forVersion(version: Int): PlatformTypeProvider {
        require(version in versions) { "$description does not describe version $version, only $versions" }

        // Types are projected on demand. The results are not cached here, because the lookups already are.
        return object : PlatformTypeProvider {
            override fun lookupPlatformType(name: String) = types[name]?.atVersion(version)
        }
    }

    companion object {
        fun isVersioned(descriptors: TypeDescriptors) = descriptors.versions.isNotEmpty()
    }
}

/**
 * @return the unversioned descriptors of the types as of [version]
 */
fun TypeDescriptors.atVersion(version: Int): TypeDescriptors {
    val source = this

    return TypeDescriptors {
        description = source.description
        types = source.types.mapNotNull { it.atVersion(version) }
    }
}

/**
 * @return the unversioned descriptor of the type as of [version] or `null` if the type does not exist in it
 */
fun TypeDescriptor.atVersion(version: Int): TypeDescriptor? {
    if (!versions.includes(version)) {
        return null
    }

    val type = this
    val variant = variants.firstOrNull { it.versions.isNotEmpty() && it.versions.includes(version) }

    return TypeDescriptor {
        name = type.name

        if (variant == null) {
            superName = type.superName
            interfaces = type.interfaces
            protection = type.protection
            flavor = type.flavor
            extensibility = type.extensibility
        } else {
            superName = variant.superName
            interfaces = variant.interfaces
            protection = variant.protection
            flavor = variant.flavor
            extensibility = variant.extensibility
        }

        fields = type.fields.atVersion(version)
        methods = type.methods.atVersion(version)
    }
}

private fun List<MemberDescriptor>.atVersion(version: Int) = mapNotNull { member ->
    if (member.versions.isEmpty()) {
        member
    } else if (member.versions.includes(version)) {
        member.copy { versions = emptyList() }
    } else {
        null
    }
}

private fun List<VersionRange>.includes(version: Int) = isEmpty() || any {
    (it.first == 0 || it.first <= version) && (it.last == 0 || version <= it.last)
}

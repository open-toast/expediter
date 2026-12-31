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

import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import protokt.v1.toasttab.expediter.v1.TypeVariant
import protokt.v1.toasttab.expediter.v1.VersionRange
import java.util.TreeMap

/**
 * Merges the descriptors of several versions of a platform into a single set of versioned descriptors.
 * Whatever is the same in every version is described once.
 */
object TypeDescriptorCompactor {
    /**
     * @param versions unversioned descriptors of the platform, by version
     */
    fun compact(description: String, versions: Map<Int, Collection<TypeDescriptor>>): TypeDescriptors {
        require(versions.isNotEmpty()) { "no versions to compact" }
        require(versions.keys.all { it > 0 }) { "versions must be positive" }

        val all = versions.keys.sorted()

        // types are sorted by name, so that the output is stable and related types are next to each other
        val byName = TreeMap<String, TreeMap<Int, TypeDescriptor>>()

        for (version in all) {
            for (type in versions.getValue(version)) {
                require(type.versions.isEmpty() && type.variants.isEmpty()) { "${type.name} is already versioned" }

                byName.getOrPut(type.name) { TreeMap() }.putIfAbsent(version, type)
            }
        }

        return TypeDescriptors {
            this.description = description
            this.versions = all
            types = byName.map { (name, byVersion) -> compact(name, byVersion, all) }
        }
    }

    private data class Header(
        val superName: String?,
        val interfaces: List<String>,
        val protection: AccessProtection,
        val flavor: TypeFlavor,
        val extensibility: TypeExtensibility
    ) {
        constructor(type: TypeDescriptor) : this(type.superName, type.interfaces, type.protection, type.flavor, type.extensibility)
    }

    private fun compact(name: String, byVersion: TreeMap<Int, TypeDescriptor>, all: List<Int>): TypeDescriptor {
        val present = byVersion.keys.toList()

        val headers = linkedMapOf<Header, MutableList<Int>>()

        for ((version, type) in byVersion) {
            headers.getOrPut(Header(type)) { mutableListOf() }.add(version)
        }

        // the type is primarily described as of its latest version, and the earlier variations are described as variants
        val primary = Header(byVersion.lastEntry().value)

        return TypeDescriptor {
            this.name = name
            superName = primary.superName
            interfaces = primary.interfaces
            protection = primary.protection
            flavor = primary.flavor
            extensibility = primary.extensibility

            versions = ranges(present, all)

            variants = headers.filterKeys { it != primary }.map { (header, headerVersions) ->
                TypeVariant {
                    versions = ranges(headerVersions, present)
                    superName = header.superName
                    interfaces = header.interfaces
                    protection = header.protection
                    flavor = header.flavor
                    extensibility = header.extensibility
                }
            }

            fields = compactMembers(byVersion, present) { it.fields }
            methods = compactMembers(byVersion, present) { it.methods }
        }
    }

    private fun compactMembers(
        byVersion: Map<Int, TypeDescriptor>,
        present: List<Int>,
        members: (TypeDescriptor) -> List<MemberDescriptor>
    ): List<MemberDescriptor> {
        val memberVersions = linkedMapOf<MemberDescriptor, MutableList<Int>>()

        for ((version, type) in byVersion) {
            val seen = hashSetOf<Pair<String, String>>()

            for (member in members(type)) {
                require(member.versions.isEmpty()) { "${type.name}.${member.requireRef.name} is already versioned" }

                // if a member is declared more than once, only the first declaration counts
                if (seen.add(member.requireRef.name to member.requireRef.signature)) {
                    memberVersions.getOrPut(member) { mutableListOf() }.add(version)
                }
            }
        }

        return memberVersions.map { (member, versions) ->
            if (versions.size == present.size) member else member.copy { this.versions = ranges(versions, present) }
        }
    }

    /**
     * Describes a subset of [within] as ranges. A range covers the versions between its ends that are in [within],
     * so a gap in [within] does not break up a range.
     *
     * @return no ranges if [versions] are all of [within]
     */
    private fun ranges(versions: List<Int>, within: List<Int>): List<VersionRange> {
        if (versions.size == within.size) {
            return emptyList()
        }

        val included = versions.toHashSet()
        val ranges = mutableListOf<VersionRange>()
        var start = -1

        for (i in 0..within.size) {
            val isIncluded = i < within.size && within[i] in included

            if (isIncluded && start < 0) {
                start = i
            } else if (!isIncluded && start >= 0) {
                val from = start
                val to = i - 1

                ranges.add(
                    VersionRange {
                        first = if (from == 0) 0 else within[from]
                        last = if (to == within.size - 1) 0 else within[to]
                    }
                )

                start = -1
            }
        }

        return ranges
    }
}

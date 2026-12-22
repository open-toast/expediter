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

import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.parser.SignatureParser
import com.toasttab.expediter.parser.TypeSignature
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.roots.RootSelector
import java.io.File
import java.util.LinkedList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

class ApplicationTypeContainer(
    val appTypes: Map<String, ApplicationType>,
    val duplicates: List<Issue.DuplicateType>
) {
    companion object {
        fun create(all: List<ApplicationType>): ApplicationTypeContainer {
            val duplicates = HashMap<String, MutableList<ClassfileSource>>()
            val types = HashMap<String, ApplicationType>()

            for (type in all) {
                types.compute(type.name) { _, v ->
                    if (v == null) {
                        type
                    } else {
                        val a = duplicates[type.name]
                        if (a != null) {
                            a.add(type.source)
                        } else {
                            duplicates[type.name] = mutableListOf(type.source, v.source)
                        }

                        v
                    }
                }
            }

            return ApplicationTypeContainer(types, duplicates.map { (k, v) -> Issue.DuplicateType(k, displayNames(v.map { it.file })) })
        }

        /**
         * Describes the files by their names. If the names are ambiguous, e.g. `build/classes/java/main`
         * and `build/classes/kotlin/main`, they are qualified with as many parent directories as it takes
         * to tell the files apart, e.g. `java/main` and `kotlin/main`.
         */
        private fun displayNames(files: List<File>): List<String> {
            val segments = files.map { it.invariantSeparatorsPath.split('/').filter(String::isNotEmpty) }
            val maxDepth = segments.maxOf { it.size }

            for (depth in 1..maxDepth) {
                val names = segments.map { it.takeLast(depth).joinToString("/") }

                if (names.toSet().size == names.size || depth == maxDepth) {
                    return names
                }
            }

            return files.map { it.name }
        }
    }
}

class InspectedTypes(
    private val appTypes: ApplicationTypeContainer,
    private val platformTypeProvider: PlatformTypeProvider
) {
    private val inspectedCache: ConcurrentMap<String, Type> = ConcurrentHashMap(appTypes.appTypes)

    private val hierarchyCache: MutableMap<String, TypeHierarchy> = hashMapOf()

    private fun lookup(signature: TypeSignature): Type? {
        return if (signature.isArray()) {
            if (signature.primitive || lookup(signature.scalarSignature()) != null) {
                PlatformType(ArrayDescriptor.create(signature.name))
            } else {
                null
            }
        } else {
            inspectedCache[signature.scalarName] ?: inspectedCache.computeIfAbsent(signature.scalarName) { _ ->
                platformTypeProvider.lookupPlatformType(signature.scalarName)?.let(::PlatformType)
            }
        }
    }

    /**
     * @param descendants names of the types whose hierarchies are being computed further up the call stack,
     * i.e. the subtypes through which [type] was reached; used to detect circular hierarchies
     */
    private fun hierarchy(type: Type, descendants: Set<String> = emptySet()): TypeHierarchy {
        val cached = hierarchyCache[type.name]

        if (cached == null) {
            val superTypes = mutableSetOf<OptionalType>()
            val superTypeNames = mutableListOf<String>()

            type.descriptor.superName?.let { superTypeNames.add(it) }
            superTypeNames.addAll(type.descriptor.interfaces)

            val visited = descendants + type.name

            for (superName in superTypeNames) {
                val signature = SignatureParser.parseInternalType(superName)
                val superType = lookup(signature)

                if (superType == null) {
                    superTypes.add(OptionalType.MissingType(signature.name))
                } else if (superType.name in visited) {
                    // the supertype is (indirectly) a subtype of this type; do not recurse into it
                    superTypes.add(OptionalType.CircularType(superType.name))
                } else {
                    val hierarchy = hierarchy(superType, visited)
                    superTypes.add(OptionalType.PresentType(superType))
                    superTypes.addAll(hierarchy.superTypes)
                }
            }

            return TypeHierarchy(type, superTypes).also {
                hierarchyCache[type.name] = it
            }
        } else {
            return cached
        }
    }

    fun resolveHierarchy(type: String): OptionalResolvedTypeHierarchy {
        val signature = SignatureParser.parseInternalType(type)
        return lookup(signature)?.let { resolveHierarchy(it) } ?: OptionalResolvedTypeHierarchy.NoType(signature.name)
    }

    fun resolveHierarchy(type: Type): ResolvedTypeHierarchy {
        return hierarchy(type).resolve()
    }

    val classes: Collection<ApplicationType> get() = appTypes.appTypes.values

    fun reachableTypes(rootSelector: RootSelector): Collection<ApplicationType> {
        if (rootSelector == RootSelector.All) {
            return appTypes.appTypes.values
        } else {
            val reachable = hashMapOf<String, ApplicationType>()
            val todo = LinkedList(appTypes.appTypes.values.filter(rootSelector::isRoot))

            while (todo.isNotEmpty()) {
                val next = todo.remove()

                if (reachable.put(next.name, next) == null) {
                    todo.addAll(next.referencedTypes.mapNotNull(appTypes.appTypes::get))
                    todo.addAll(hierarchy(next).presentSuperTypes().filterIsInstance<ApplicationType>())
                }
            }

            return reachable.values
        }
    }

    val duplicateTypes: Collection<Issue.DuplicateType> get() = appTypes.duplicates
}

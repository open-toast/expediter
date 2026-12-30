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
import java.util.LinkedList
import java.util.Optional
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

            return ApplicationTypeContainer(types, duplicates.map { (k, v) -> Issue.DuplicateType(k, v.map { it.file.name }) })
        }
    }
}

class InspectedTypes(
    private val appTypes: ApplicationTypeContainer,
    private val platformTypeProvider: PlatformTypeProvider
) {
    // Lookups are cached, including the failed ones, which are recorded as empty optionals.
    // A missing type is typically referenced many times, and, without this, each reference would query
    // the platform type providers again.
    private val inspectedCache: ConcurrentMap<String, Optional<Type>> = ConcurrentHashMap()

    // Keyed by type rather than by name, because an application type and the platform type
    // that shadows it share the same name but have different hierarchies.
    private val hierarchyCache: MutableMap<Type, TypeHierarchy> = hashMapOf()

    /**
     * Resolves a type by name the way the runtime does. Platform types take precedence over application types
     * of the same name, because class loaders delegate to the platform (boot) class loader first. For example,
     * a copy of `org.json` bundled with an Android application is never loaded; the copy in the Android framework is.
     */
    private fun lookup(signature: TypeSignature): Type? {
        return if (signature.isArray()) {
            if (signature.primitive || lookup(signature.scalarSignature()) != null) {
                val cached = inspectedCache[signature.name] ?: inspectedCache.computeIfAbsent(signature.name) { name ->
                    Optional.of(PlatformType(ArrayDescriptor.create(name)))
                }

                cached.get()
            } else {
                null
            }
        } else {
            val cached = inspectedCache[signature.scalarName] ?: inspectedCache.computeIfAbsent(signature.scalarName) { name ->
                Optional.ofNullable(platformTypeProvider.lookupPlatformType(name)?.let(::PlatformType) ?: appTypes.appTypes[name])
            }

            cached.orElse(null)
        }
    }

    /**
     * @param descendants the types whose hierarchies are being computed further up the call stack,
     * i.e. the subtypes through which [type] was reached; used to detect circular hierarchies. These are types
     * and not names, because an application type and the platform type that shadows it share the same name.
     */
    private fun hierarchy(type: Type, descendants: Set<Type> = emptySet()): TypeHierarchy {
        val cached = hierarchyCache[type]

        if (cached == null) {
            val superTypes = mutableSetOf<OptionalType>()
            val superTypeNames = mutableListOf<String>()

            type.descriptor.superName?.let { superTypeNames.add(it) }
            superTypeNames.addAll(type.descriptor.interfaces)

            val visited = descendants + type

            for (superName in superTypeNames) {
                val signature = SignatureParser.parseInternalType(superName)
                val superType = lookup(signature)

                if (superType == null) {
                    superTypes.add(OptionalType.MissingType(signature.name))
                } else if (superType in visited) {
                    // the supertype is (indirectly) a subtype of this type; do not recurse into it
                    superTypes.add(OptionalType.CircularType(superType.name))
                } else {
                    val hierarchy = hierarchy(superType, visited)
                    superTypes.add(OptionalType.PresentType(superType))
                    superTypes.addAll(hierarchy.superTypes)
                }
            }

            return TypeHierarchy(type, superTypes).also {
                hierarchyCache[type] = it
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

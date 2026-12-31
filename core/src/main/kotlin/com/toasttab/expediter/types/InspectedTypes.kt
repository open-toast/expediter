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
import com.toasttab.expediter.provider.PlatformTypeLayers
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.scanner.IndexedClassfileSource
import com.toasttab.expediter.scanner.PersistentTypeCache
import com.toasttab.expediter.scanner.defaultParallelism
import com.toasttab.expediter.scanner.mapInParallel
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

/**
 * The application types of a classpath. The first occurrence of a type that is defined by multiple sources wins.
 *
 * A container is either created from types that are already parsed, or from [IndexedClassfileSource]s, in which case
 * the types are parsed when they are first looked up.
 */
class ApplicationTypeContainer private constructor(
    private val parsed: Map<String, ApplicationType>?,
    private val owners: Map<String, IndexedClassfileSource>,
    private val sources: List<IndexedClassfileSource>,
    val duplicates: List<Issue.DuplicateType>
) {
    constructor(appTypes: Map<String, ApplicationType>, duplicates: List<Issue.DuplicateType>) : this(appTypes, emptyMap(), emptyList(), duplicates)

    /**
     * Writes the types that were parsed so far to the persistent caches of the sources that have one.
     */
    fun save(parallelism: Int = defaultParallelism()) {
        sources.mapInParallel(parallelism) { it.save() }
    }

    /**
     * The names of the application types.
     */
    val names: Set<String> get() = parsed?.keys ?: owners.keys

    /**
     * All application types by name. The types that are not parsed yet are parsed on first access;
     * prefer [type] to look up a single type.
     */
    val appTypes: Map<String, ApplicationType> by lazy {
        parsed ?: run {
            load(owners.keys)

            owners.keys.mapNotNull(::type).associateByTo(LinkedHashMap()) { it.name }
        }
    }

    /**
     * Returns the application type with the given name, parsing it first if necessary.
     */
    fun type(name: String): ApplicationType? = if (parsed != null) parsed[name] else owners[name]?.type(name)

    /**
     * Returns the source of the application type with the given name, without parsing the type.
     */
    fun source(name: String): ClassfileSource? = if (parsed != null) parsed[name]?.source else owners[name]?.source

    /**
     * Parses the types with the given names on up to [parallelism] threads, so that looking them up later is cheap.
     */
    fun load(names: Collection<String>, parallelism: Int = defaultParallelism()) {
        if (parsed != null) {
            return
        }

        val batches = names.groupBy { owners[it] }.flatMap { (owner, batch) ->
            if (owner == null) emptyList() else batch.chunked(LOAD_BATCH_SIZE).map { owner to it }
        }

        batches.mapInParallel(parallelism) { (owner, batch) -> owner.load(batch) }
    }

    companion object {
        // large sources are split, so that they are parsed by multiple threads
        private const val LOAD_BATCH_SIZE = 256

        fun create(all: List<ApplicationType>): ApplicationTypeContainer {
            val duplicates = LinkedHashMap<String, MutableList<ClassfileSource>>()
            val types = HashMap<String, ApplicationType>()

            for (type in all) {
                val first = types.putIfAbsent(type.name, type)

                if (first != null) {
                    duplicates.getOrPut(type.name) { mutableListOf(first.source) }.add(type.source)
                }
            }

            return ApplicationTypeContainer(types, duplicates.toIssues())
        }

        /**
         * Creates a container, the types of which are parsed when they are first looked up.
         */
        fun lazy(sources: List<IndexedClassfileSource>): ApplicationTypeContainer {
            val duplicates = LinkedHashMap<String, MutableList<ClassfileSource>>()
            val owners = HashMap<String, IndexedClassfileSource>()

            for (source in sources) {
                for (name in source.names) {
                    val first = owners.putIfAbsent(name, source)

                    if (first != null) {
                        duplicates.getOrPut(name) { mutableListOf(first.source) }.add(source.source)
                    }
                }
            }

            return ApplicationTypeContainer(null, owners, sources, duplicates.toIssues())
        }

        /**
         * Indexes the sources on up to [parallelism] threads and creates a container,
         * the types of which are parsed when they are first looked up.
         */
        fun lazy(sources: Iterable<ClassfileSource>, parallelism: Int = defaultParallelism(), cache: PersistentTypeCache? = null): ApplicationTypeContainer =
            lazy(sources.toList().mapInParallel(parallelism) { IndexedClassfileSource(it, cache) })

        private fun Map<String, List<ClassfileSource>>.toIssues() = map { (name, sources) ->
            // the first occurrence, which is the one that is used, is listed second
            Issue.DuplicateType(name, (listOf(sources[1], sources[0]) + sources.drop(2)).map { it.file.name })
        }
    }
}

class InspectedTypes(
    private val appTypes: ApplicationTypeContainer,
    private val platform: PlatformTypeLayers
) {
    constructor(appTypes: ApplicationTypeContainer, platformTypeProvider: PlatformTypeProvider) :
        this(appTypes, PlatformTypeLayers(platformTypeProvider))

    // Lookups are cached, including the failed ones, which are recorded as empty optionals.
    // A missing type is typically referenced many times, and, without this, each reference would query
    // the platform type providers again.
    private val inspectedCache: ConcurrentMap<String, Optional<Type>> = ConcurrentHashMap()

    private val bootCache: ConcurrentMap<String, Optional<BootType>> = ConcurrentHashMap()

    // Boot types are tracked by identity; a boot type and the application type that it shadows share the same name.
    private val bootTypes: MutableSet<Type> = ConcurrentHashMap.newKeySet()

    // Keyed by type rather than by name, because an application type and the platform type
    // that shadows it share the same name but have different hierarchies.
    // Hierarchies are computed recursively, so they are put into the cache rather than computed in place;
    // threads that race for the same type compute equal hierarchies.
    private val hierarchyCache: ConcurrentMap<Type, TypeHierarchy> = ConcurrentHashMap()

    private class BootType(val type: PlatformType, val hidden: Boolean)

    /**
     * Looks up a type on the boot classpath, including the types that are hidden.
     */
    private fun lookupBoot(name: String): BootType? {
        val cached = bootCache[name] ?: bootCache.computeIfAbsent(name) {
            val type = platform.boot.lookupPlatformType(name)?.let { BootType(PlatformType(it), false) }
                ?: platform.hidden.lookupPlatformType(name)?.let { BootType(PlatformType(it), true) }

            type?.let { bootTypes.add(it.type) }

            Optional.ofNullable(type)
        }

        return cached.orElse(null)
    }

    /**
     * Resolves a type by name the way the runtime does. Class loaders delegate to their parents first,
     * so that boot types take precedence over provided types, which, in turn, take precedence over application types
     * of the same name. For example, a copy of `org.json` bundled with an Android application is never loaded;
     * the copy in the Android framework is.
     *
     * A hidden boot type only stands in for a provided or an application type of the same name. On its own,
     * it is not available to the application.
     */
    private fun lookupScalar(name: String): Type? {
        val cached = inspectedCache[name] ?: inspectedCache.computeIfAbsent(name) {
            val boot = lookupBoot(name)

            val type = if (boot != null && !boot.hidden) {
                boot.type
            } else {
                val shadowed = platform.provided.lookupPlatformType(name)?.let(::PlatformType) ?: appTypes.type(name)

                if (boot != null && shadowed != null) boot.type else shadowed
            }

            Optional.ofNullable(type)
        }

        return cached.orElse(null)
    }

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
            lookupScalar(signature.scalarName)
        }
    }

    /**
     * Resolves a supertype of a boot type. The boot class loader sees every type on the boot classpath,
     * including the hidden ones.
     *
     * Descriptors of boot types are not necessarily self-contained, so, if the supertype is not on the boot classpath,
     * it is resolved like any other type.
     */
    private fun lookupFromBoot(signature: TypeSignature) = lookupBoot(signature.scalarName)?.type ?: lookup(signature)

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
                val superType = if (type in bootTypes) lookupFromBoot(signature) else lookup(signature)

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

    /**
     * An application type is shadowed if a boot or a provided type of the same name takes precedence over it.
     * A shadowed type is never loaded, so it is not inspected.
     */
    private fun isShadowed(type: ApplicationType) = lookupScalar(type.name) !== type

    private fun loadedAppType(name: String) = appTypes.type(name)?.takeUnless(::isShadowed)

    /**
     * Parses the given types and their application supertypes, which are needed to compute their hierarchies.
     */
    private fun load(names: Collection<String>, loaded: MutableSet<String>, parallelism: Int) {
        var batch = names.filter(loaded::add)

        while (batch.isNotEmpty()) {
            appTypes.load(batch, parallelism)

            batch = batch.flatMap { name ->
                appTypes.type(name)?.descriptor?.let { listOfNotNull(it.superName) + it.interfaces } ?: emptyList()
            }.filter { it in appTypes.names && loaded.add(it) }
        }
    }

    /**
     * Application types are parsed as they are reached, level by level: the types of a level are parsed in parallel
     * before they are examined.
     *
     * @return the application types that are loaded at runtime, starting from the roots, i.e. excluding the types
     * that are not reachable from the roots and the types that are shadowed by boot or provided types
     */
    @JvmOverloads
    fun reachableTypes(rootSelector: RootSelector, parallelism: Int = defaultParallelism()): Collection<ApplicationType> {
        val names = appTypes.names
        val loaded = hashSetOf<String>()

        val rootsBySource = names.associateWith { rootSelector.isRoot(appTypes.source(it)!!) }

        val roots = if (rootsBySource.values.any { it == null }) {
            // the selector needs to see the types
            load(names, loaded, parallelism)
            names.filter { name -> appTypes.type(name)?.let(rootSelector::isRoot) == true }
        } else {
            names.filter { rootsBySource[it] == true }
        }

        val reachable = LinkedHashMap<String, ApplicationType>()
        val visited = hashSetOf<String>()
        var level: Collection<String> = roots

        while (level.isNotEmpty()) {
            load(level, loaded, parallelism)

            val next = LinkedHashSet<String>()

            for (name in level) {
                if (visited.add(name)) {
                    val type = loadedAppType(name) ?: continue

                    reachable[name] = type

                    type.referencedTypes.filterTo(next) { it in names && it !in visited }
                    hierarchy(type).presentSuperTypes().filterIsInstance<ApplicationType>().mapTo(next) { it.name }
                }
            }

            level = next
        }

        return reachable.values
    }

    val duplicateTypes: Collection<Issue.DuplicateType> get() = appTypes.duplicates
}

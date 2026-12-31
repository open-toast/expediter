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

package com.toasttab.expediter.gradle.service

import com.toasttab.expediter.provider.JvmTypeProvider
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.scanner.IndexedClassfileSource
import com.toasttab.expediter.scanner.PersistentTypeCache
import com.toasttab.expediter.scanner.defaultParallelism
import com.toasttab.expediter.scanner.mapInParallel
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.ClassfileSource
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import java.util.concurrent.ConcurrentHashMap

/**
 * An ordered list of class file sources. The order matters, because the first occurrence of a duplicated type wins.
 */
@JvmInline
private value class Classpath(val sources: List<ClassfileSource>)

/**
 * Caches parsed application types for the duration of a build.
 *
 * Types are cached per source, i.e. per jar or class directory, so that a class of a source that is shared by multiple
 * tasks, like a common library on the runtime classpaths of many subprojects, is only parsed once per build,
 * even if the classpaths are otherwise different. Classes are parsed when a check first needs them, so the classes
 * that no check reaches are never parsed. The parsed classes of dependencies are also kept on disk between builds. The source type is part of the key, because it is recorded
 * in the parsed types and determines whether they are roots.
 *
 * On top of that, whole containers are cached per list of sources, which lets multiple checks
 * over the same application classes, e.g. against different platforms, share the same container.
 *
 * The sources of a classpath are parsed in parallel.
 */
abstract class ApplicationTypeCache : BuildService<ApplicationTypeCache.Parameters>, AutoCloseable {
    interface Parameters : BuildServiceParameters {
        /**
         * The number of threads that parse the sources of a classpath.
         */
        val parallelism: Property<Int>

        /**
         * The directory that keeps the parsed classes of dependencies between builds. They are not kept if it is not set.
         */
        val cacheDir: DirectoryProperty
    }

    private val persistentCache by lazy { parameters.cacheDir.orNull?.let { PersistentTypeCache(it.asFile) } }

    /**
     * The number of threads that parse sources and inspect types.
     */
    val parallelism by lazy { parameters.parallelism.getOrElse(defaultParallelism()) }

    private val sources = ConcurrentHashMap<ClassfileSource, IndexedClassfileSource>()
    private val containers = ConcurrentHashMap<Classpath, ApplicationTypeContainer>()
    private val jvmPlatforms = ConcurrentHashMap<Int, JvmTypeProvider>()

    /**
     * Returns the platform APIs of the given Java version. Creating the provider involves indexing
     * the `ct.sym` archive of the JDK, so providers are shared between the tasks of a build
     * and closed when the build finishes.
     */
    fun jvmPlatform(jvmVersion: Int): PlatformTypeProvider = jvmPlatforms.computeIfAbsent(jvmVersion) {
        JvmTypeProvider.forTarget(it)
    }

    override fun close() {
        persistentCache?.let { cache ->
            sources.values.toList().mapInParallel(parallelism) { it.save() }
            cache.cleanup()
        }

        for (provider in jvmPlatforms.values) {
            provider.close()
        }
    }

    fun resolve(files: Iterable<ClassfileSource>): ApplicationTypeContainer = containers.computeIfAbsent(Classpath(files.toList())) { classpath ->
        ApplicationTypeContainer.lazy(classpath.sources.mapInParallel(parallelism, ::indexed))
    }

    private fun indexed(source: ClassfileSource) = sources.computeIfAbsent(source) { IndexedClassfileSource(it, persistentCache) }
}

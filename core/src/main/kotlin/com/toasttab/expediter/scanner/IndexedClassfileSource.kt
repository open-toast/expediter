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

package com.toasttab.expediter.scanner

import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * A jar or a class directory, the class files of which are parsed on demand.
 *
 * Classes are indexed by the paths of their class files, e.g. `com/foo/Bar.class` is expected to define
 * `com/foo/Bar`, which is how a class loader finds them. A class file that defines a different type than its path
 * implies cannot be loaded and is ignored. Building the index does not read the class files.
 *
 * The classes of an aar are in a nested jar, which can only be read as a whole, so they are all parsed up front.
 *
 * A source can be shared by multiple threads and classpaths; each class file is parsed at most once.
 */
class IndexedClassfileSource @JvmOverloads constructor(
    val source: ClassfileSource,
    /**
     * Where the parsed types are kept between runs, if anywhere. The types that earlier runs parsed are read
     * from the cache the first time a type of this source is needed, and [save] writes them back.
     */
    private val cache: PersistentTypeCache? = null
) {
    private val parsed = ConcurrentHashMap<String, ApplicationType?>()

    // whether types were parsed that are not in the cache
    private val dirty = AtomicBoolean()

    private val cached: Unit by lazy {
        cache?.read(source)?.forEach { parsed.putIfAbsent(it.name, it) }
        Unit
    }

    // class files of a class directory by the names of their types; null for archives
    private val files: Map<String, File>?

    /**
     * The names of the types of this source, in the order of their class files.
     */
    val names: Set<String>

    init {
        val file = source.file

        when {
            file.isDirectory -> {
                files = file.walkTopDown()
                    .filter { it.isFile && ClasspathScanner.isClassFile(it.name) }
                    .associateByTo(LinkedHashMap()) { it.relativeTo(file).invariantSeparatorsPath.removeSuffix(CLASS_SUFFIX) }
                names = files.keys
            }

            file.name.endsWith(".jar") -> {
                files = null
                names = ZipFile(file).use { jar ->
                    jar.entries().asSequence()
                        .filter { !it.isDirectory && ClasspathScanner.isClassFile(it.name) }
                        .mapTo(LinkedHashSet()) { it.name.removeSuffix(CLASS_SUFFIX) }
                }
            }

            else -> {
                // aars and files that have no classes
                files = null

                cached

                if (parsed.isEmpty()) {
                    for (type in ClasspathScanner(listOf(source), parallelism = 1).scan(TypeParsers::applicationType)) {
                        parsed.putIfAbsent(type.name, type)
                    }

                    dirty.set(parsed.isNotEmpty())
                }

                names = LinkedHashSet(parsed.keys)
            }
        }
    }

    private fun parse(name: String, open: () -> java.io.InputStream): ApplicationType? {
        val type = try {
            open().use { TypeParsers.applicationType(it, source) }
        } catch (e: Exception) {
            throw RuntimeException("could not parse $name$CLASS_SUFFIX", e)
        }

        dirty.set(true)

        // a class file that is not where a class loader looks for its type
        return type.takeIf { it.name == name }
    }

    /**
     * Parses the types with the given names, unless they are already parsed. Names that this source
     * does not have are ignored.
     */
    fun load(names: Collection<String>) {
        if (names.none { it in this.names && !parsed.containsKey(it) }) {
            return
        }

        cached

        val missing = names.filter { it in this.names && !parsed.containsKey(it) }

        if (missing.isEmpty()) {
            return
        }

        if (files != null) {
            for (name in missing) {
                parsed.computeIfAbsent(name) { parse(name) { files.getValue(name).inputStream() } }
            }
        } else {
            ZipFile(source.file).use { jar ->
                for (name in missing) {
                    parsed.computeIfAbsent(name) { parse(name) { jar.getInputStream(jar.getEntry(name + CLASS_SUFFIX)) } }
                }
            }
        }
    }

    /**
     * Returns the type with the given name, parsing it first if necessary.
     */
    fun type(name: String): ApplicationType? {
        if (name !in names) {
            return null
        }

        return parsed[name] ?: run {
            load(listOf(name))
            parsed[name]
        }
    }

    /**
     * Writes the parsed types to the cache, if there is one and if any type was parsed since they were read from it.
     */
    fun save() {
        if (cache != null && dirty.compareAndSet(true, false)) {
            cache.write(source, parsed.values.filterNotNull())
        }
    }

    private companion object {
        const val CLASS_SUFFIX = ".class"
    }
}

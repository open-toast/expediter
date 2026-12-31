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

import com.toasttab.expediter.types.ClassfileSource
import java.io.InputStream
import java.lang.Exception
import java.lang.RuntimeException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class ClasspathScanner @JvmOverloads constructor(
    private val elements: Iterable<ClassfileSource>,
    /**
     * The number of threads that scan the elements; 1 scans them one by one on the calling thread.
     */
    private val parallelism: Int = defaultParallelism()
) {
    /**
     * Parses the class files of each element. The elements are scanned in parallel, so [parse] must be safe to call
     * from multiple threads, unless the parallelism is 1. The results are in the order of the elements.
     */
    fun <T> scan(parse: (stream: InputStream, source: ClassfileSource) -> T): List<T> =
        elements.toList().mapInParallel(parallelism) { types(it, parse) }.flatten()

    private fun <T> parseEntry(name: String, stream: InputStream, source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T) =
        try {
            parse(stream, source)
        } catch (e: Exception) {
            throw RuntimeException("could not parse $name", e)
        }

    private fun <T> scanZipStream(stream: ZipInputStream, source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T) = generateSequence { stream.nextEntry }
        .filter { isClassFile(it.name) }
        .map { parseEntry(it.name, stream, source, parse) }
        .toList()

    /**
     * Jars are read via the central directory, which, unlike reading them as a stream, does not inflate
     * the entries that are skipped, does not verify the signatures of signed jars, and supports archives
     * that cannot be read sequentially.
     */
    fun <T> scanJar(source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T): List<T> =
        ZipFile(source.file).use { jar ->
            jar.entries().asSequence()
                .filter { !it.isDirectory && isClassFile(it.name) }
                .map { entry ->
                    jar.getInputStream(entry).use { parseEntry(entry.name, it, source, parse) }
                }
                .toList()
        }

    fun <T> scanAar(source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T): List<T> =
        ZipFile(source.file).use { aar ->
            when (val classesEntry = aar.getEntry("classes.jar")) {
                null -> emptyList()
                else -> {
                    // the nested jar can only be read as a stream
                    ZipInputStream(aar.getInputStream(classesEntry).buffered()).use {
                        scanZipStream(it, source, parse)
                    }
                }
            }
        }

    fun <T> scanClassDir(source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T): List<T> =
        source.file.walkTopDown().filter { isClassFile(it.name) }.map {
            it.inputStream().use { classStream ->
                parse(classStream, source)
            }
        }.toList()

    private fun <T> types(source: ClassfileSource, parse: (stream: InputStream, source: ClassfileSource) -> T) =
        when {
            source.file.isDirectory -> scanClassDir(source, parse)
            source.file.name.endsWith(".jar") -> scanJar(source, parse)
            source.file.name.endsWith(".aar") -> scanAar(source, parse)
            else -> emptyList()
        }

    internal companion object {
        fun isClassFile(name: String) = name.endsWith(".class") &&
            !name.startsWith("META-INF/versions") && // mrjars not supported yet
            !name.endsWith("package-info.class") &&
            !name.endsWith("module-info.class")
    }
}

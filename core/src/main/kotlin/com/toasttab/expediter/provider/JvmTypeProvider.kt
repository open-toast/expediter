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

import com.toasttab.expediter.parser.TypeParsers
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import java.io.Closeable
import java.lang.module.ModuleFinder
import java.lang.module.ModuleReader
import java.lang.module.ModuleReference
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import kotlin.io.path.pathString

/**
 * Provides the platform APIs of a specific Java version, like `javac --release` does.
 *
 * The APIs are read from the `ct.sym` archive of the current JDK, which describes the public APIs of the Java
 * versions that the JDK can target. Older JDKs (up to 21) do not describe their own version in `ct.sym`;
 * like `javac`, the provider then reads the exported packages of the system modules of the runtime image instead.
 *
 * The provider holds on to the files that it reads and must be closed when it is no longer needed.
 */
class JvmTypeProvider private constructor(
    private val delegate: CloseablePlatformTypeProvider
) : PlatformTypeProvider, Closeable {
    /**
     * Closes the underlying files. The provider cannot be used afterwards.
     */
    override fun close() {
        delegate.close()
    }

    override fun lookupPlatformType(name: String) = delegate.lookupPlatformType(name)

    private interface CloseablePlatformTypeProvider : PlatformTypeProvider, Closeable

    private class CtSymTypeProvider(
        private val ctSym: JarFile,
        private val paths: Map<String, String>
    ) : CloseablePlatformTypeProvider {
        override fun lookupPlatformType(name: String): TypeDescriptor? {
            return paths[name]?.let { path ->
                val entry = ctSym.getJarEntry(path)

                // files in the ct.sym archive are just stripped down class files,
                // so we can parse them directly
                ctSym.getInputStream(entry).use {
                    TypeParsers.typeDescriptor(it)
                }
            }
        }

        override fun close() {
            ctSym.close()
        }
    }

    /**
     * Reads the types from the system modules of the runtime image. The types are limited to the packages
     * that the modules export unconditionally, which mirrors the contents of `ct.sym`: JDK internals,
     * such as `jdk.internal.misc`, are not visible.
     */
    private class SystemModulesTypeProvider : CloseablePlatformTypeProvider {
        // maps the internal name of each unconditionally exported package to the system module that contains it
        private val exportedPackages: Map<String, ModuleReference> = hashMapOf<String, ModuleReference>().apply {
            for (module in ModuleFinder.ofSystem().findAll()) {
                for (export in module.descriptor().exports()) {
                    if (!export.isQualified) {
                        put(export.source().replace('.', '/'), module)
                    }
                }
            }
        }

        private val readers = ConcurrentHashMap<ModuleReference, ModuleReader>()

        @Volatile
        private var closed = false

        override fun lookupPlatformType(name: String): TypeDescriptor? {
            check(!closed) { "provider is closed" }

            val module = exportedPackages[name.substringBeforeLast('/', "")] ?: return null
            val reader = readers.computeIfAbsent(module) { it.open() }

            return reader.open("$name.class").orElse(null)?.use {
                TypeParsers.typeDescriptor(it)
            }
        }

        override fun close() {
            closed = true
            readers.values.forEach(ModuleReader::close)
        }
    }

    companion object {
        /**
         * Creates a PlatformTypeProvider equivalent to `javac --release jvmTarget`.
         *
         * @throws IllegalArgumentException if the current JDK cannot target the version
         */
        fun forTarget(jvmTarget: Int): JvmTypeProvider {
            val ctSym = findCtSymFile()
            // files are prefixed with the version, 9=9, 10=A, 11=B, etc.
            val jvmVersion = if (jvmTarget < 10) {
                '0' + jvmTarget
            } else {
                'A' + jvmTarget - 10
            }

            // Up to Java 21, ct.sym does not describe the version of the JDK that it ships with. Instead, it has
            // a marker, e.g. B/system-modules on Java 11, which tells javac to read the runtime image.
            if (ctSym.getJarEntry("$jvmVersion/system-modules") != null) {
                ctSym.close()

                return JvmTypeProvider(SystemModulesTypeProvider())
            }

            val paths = nameToPath(ctSym, jvmVersion)

            if (paths.isEmpty()) {
                ctSym.close()

                // without this check, every platform type would be silently reported as missing
                throw IllegalArgumentException(
                    "Platform APIs for Java $jvmTarget are not available on the current JVM (${System.getProperty("java.version")}). " +
                        "Run on a JVM that supports `--release $jvmTarget`."
                )
            }

            return JvmTypeProvider(CtSymTypeProvider(ctSym, paths))
        }

        /**
         * Creates a PlatformTypeProvider for the version of the JVM that is running this code.
         */
        fun forCurrentJvm() = forTarget(Runtime.version().feature())

        private fun findCtSymFile() = JarFile(Paths.get(System.getProperty("java.home"), "lib", "ct.sym").pathString)

        /**
         * build a map from jvm type name to the location of the signature file in the ct.sym archive
         */
        private fun nameToPath(ctSym: JarFile, jvmVersion: Char): Map<String, String> {
            val paths = mutableMapOf<String, String>()

            for (entry in ctSym.entries()) {
                // the name of each entry is `$versions/$module/$name.sig`
                // where `versions` is the string with all supported versions, e.g. 89A for java 8-10,
                // `module` is the name of the java module, e.g. java.base, and is optional,
                // and `name` is the regular, `/`-separated JVM name
                if (entry.name.endsWith(".sig")) {
                    var separatorIdx = entry.name.indexOf('/')

                    val encodedVersion = entry.name.substring(0, separatorIdx)

                    if (encodedVersion.contains(jvmVersion)) {
                        val nextSeparatorIdx = entry.name.indexOf('/', startIndex = separatorIdx + 1)

                        if (nextSeparatorIdx >= 0 && entry.name.substring(separatorIdx + 1, nextSeparatorIdx)
                                .contains('.')
                        ) {
                            separatorIdx = nextSeparatorIdx
                        }

                        paths[entry.name.substring(separatorIdx + 1, entry.name.length - 4)] = entry.name
                    }
                }
            }

            return paths
        }
    }
}

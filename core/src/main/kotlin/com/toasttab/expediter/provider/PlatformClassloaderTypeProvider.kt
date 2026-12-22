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
import java.lang.module.ModuleFinder
import java.lang.module.ModuleReader
import java.lang.module.ModuleReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides the public APIs of the JVM that is running this code.
 *
 * Types are read from the system modules of the runtime image and are limited to the packages
 * that the modules export unconditionally. This mirrors `ct.sym`, which backs [JvmTypeProvider]:
 * JDK internals such as `jdk.internal.misc` are not visible, whereas modules that are defined
 * to the application class loader rather than to the platform class loader, e.g. `jdk.compiler`, are.
 */
object PlatformClassloaderTypeProvider : PlatformTypeProvider {
    // maps the internal name of each unconditionally exported package to the system module that contains it
    private val exportedPackages: Map<String, ModuleReference> by lazy {
        val packages = hashMapOf<String, ModuleReference>()

        for (module in ModuleFinder.ofSystem().findAll()) {
            for (export in module.descriptor().exports()) {
                if (!export.isQualified) {
                    packages[export.source().replace('.', '/')] = module
                }
            }
        }

        packages
    }

    private val readers = ConcurrentHashMap<ModuleReference, ModuleReader>()

    override fun lookupPlatformType(name: String): TypeDescriptor? {
        val module = exportedPackages[name.substringBeforeLast('/', "")] ?: return null
        val reader = readers.computeIfAbsent(module) { it.open() }

        return reader.open("$name.class").orElse(null)?.use {
            TypeParsers.typeDescriptor(it)
        }
    }
}

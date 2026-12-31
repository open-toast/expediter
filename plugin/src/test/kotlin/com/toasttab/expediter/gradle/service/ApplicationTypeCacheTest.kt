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

import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNotSameInstanceAs
import strikt.assertions.isSameInstanceAs
import java.io.File

class ApplicationTypeCacheTest {
    @TempDir
    lateinit var dir: File

    private val cache = ProjectBuilder.builder().build().gradle.sharedServices
        .registerIfAbsent("cache", ApplicationTypeCache::class.java) { }
        .get()

    // creates a class directory that contains a copy of the given class
    private fun classDir(name: String, cls: Class<*>): File {
        val path = cls.name.replace('.', '/') + ".class"
        val target = File(dir, "$name/$path")
        target.parentFile.mkdirs()
        cls.classLoader.getResourceAsStream(path)!!.use { target.writeBytes(it.readBytes()) }
        return File(dir, name)
    }

    private val typeName = ApplicationTypeCacheTest::class.java.name.replace('.', '/')
    private val otherTypeName = ApplicationTypeCache::class.java.name.replace('.', '/')

    @Test
    fun `sources shared by different classpaths are parsed once`() {
        val shared = ClassfileSource(classDir("shared", ApplicationTypeCacheTest::class.java), ClassfileSourceType.EXTERNAL_DEPENDENCY)
        val other = ClassfileSource(classDir("other", ApplicationTypeCache::class.java), ClassfileSourceType.EXTERNAL_DEPENDENCY)

        val first = cache.resolve(listOf(shared, other))
        val second = cache.resolve(listOf(shared))

        expectThat(first.appTypes.keys).isEqualTo(setOf(typeName, otherTypeName))
        expectThat(second.appTypes.keys).isEqualTo(setOf(typeName))
        expectThat(second.appTypes[typeName]).isSameInstanceAs(first.appTypes[typeName])
    }

    @Test
    fun `sources are parsed one by one when the parallelism is 1`() {
        val sequential = ProjectBuilder.builder().build().gradle.sharedServices
            .registerIfAbsent("cache", ApplicationTypeCache::class.java) { parameters.parallelism.set(1) }
            .get()

        val shared = ClassfileSource(classDir("shared", ApplicationTypeCacheTest::class.java), ClassfileSourceType.EXTERNAL_DEPENDENCY)
        val other = ClassfileSource(classDir("other", ApplicationTypeCache::class.java), ClassfileSourceType.EXTERNAL_DEPENDENCY)

        expectThat(sequential.resolve(listOf(shared, other)).appTypes.keys).isEqualTo(setOf(typeName, otherTypeName))
    }

    @Test
    fun `identical classpaths share a container`() {
        val source = ClassfileSource(classDir("shared", ApplicationTypeCacheTest::class.java), ClassfileSourceType.PROJECT)

        expectThat(cache.resolve(listOf(source))).isSameInstanceAs(cache.resolve(setOf(source)))
    }

    @Test
    fun `same file with a different source type is not shared`() {
        val classes = classDir("shared", ApplicationTypeCacheTest::class.java)

        val asProject = cache.resolve(listOf(ClassfileSource(classes, ClassfileSourceType.PROJECT)))
        val asDependency = cache.resolve(listOf(ClassfileSource(classes, ClassfileSourceType.EXTERNAL_DEPENDENCY)))

        expectThat(asProject).isNotSameInstanceAs(asDependency)
        expectThat(asProject.appTypes.getValue(typeName).source.type).isEqualTo(ClassfileSourceType.PROJECT)
        expectThat(asDependency.appTypes.getValue(typeName).source.type).isEqualTo(ClassfileSourceType.EXTERNAL_DEPENDENCY)
    }
}

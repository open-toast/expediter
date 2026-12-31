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

import com.toasttab.expediter.parser.ApplicationTypeCodec
import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isNull
import strikt.assertions.isSameInstanceAs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry

class PersistentTypeCacheTest {
    @TempDir
    lateinit var dir: File

    private val classes = listOf(PersistentTypeCacheTest::class.java, IndexedClassfileSource::class.java, ApplicationTypeCodec::class.java)

    private fun Class<*>.internalName() = name.replace('.', '/')

    private fun Class<*>.bytes() = classLoader.getResourceAsStream(internalName() + ".class")!!.use { it.readBytes() }

    private fun jar(name: String = "lib.jar", type: ClassfileSourceType = ClassfileSourceType.EXTERNAL_DEPENDENCY): ClassfileSource {
        val file = File(dir, name)

        JarOutputStream(file.outputStream(), Manifest()).use { jar ->
            for (cls in classes) {
                jar.putNextEntry(ZipEntry(cls.internalName() + ".class"))
                jar.write(cls.bytes())
                jar.closeEntry()
            }
        }

        return ClassfileSource(file, type)
    }

    private val cacheDir get() = File(dir, "cache")
    private val cache get() = PersistentTypeCache(cacheDir)

    private fun entries() = cacheDir.listFiles().orEmpty().toList()

    private fun expectSame(actual: ApplicationType, expected: ApplicationType) {
        expectThat(actual.descriptor).isEqualTo(expected.descriptor)
        expectThat(actual.memberAccess).isEqualTo(expected.memberAccess)
        expectThat(actual.referencedTypes).isEqualTo(expected.referencedTypes)
        expectThat(actual.interfaceMethodOwners).isEqualTo(expected.interfaceMethodOwners)
        expectThat(actual.classMethodOwners).isEqualTo(expected.classMethodOwners)
        expectThat(actual.source).isEqualTo(expected.source)
    }

    @Test
    fun `types survive a round trip through the codec`() {
        val source = ClassfileSource(File("lib.jar"), ClassfileSourceType.EXTERNAL_DEPENDENCY)
        val types = classes.map { TypeParsers.applicationType(it.bytes().inputStream(), source) }

        val bytes = ByteArrayOutputStream().also { ApplicationTypeCodec.write(types, it) }.toByteArray()
        val read = ApplicationTypeCodec.read(ByteArrayInputStream(bytes), source)

        expectThat(read).isNotNull().get { size }.isEqualTo(types.size)

        for ((actual, expected) in read!!.zip(types)) {
            expectSame(actual, expected)
        }

        // equal strings are one instance
        expectThat(read[0].descriptor.superName).isSameInstanceAs(read[1].descriptor.superName)
    }

    @Test
    fun `the codec rejects foreign data and skips other versions`() {
        val source = ClassfileSource(File("lib.jar"), ClassfileSourceType.EXTERNAL_DEPENDENCY)

        expectThrows<IOException> { ApplicationTypeCodec.read(ByteArrayInputStream(ByteArray(64)), source) }

        val bytes = ByteArrayOutputStream().also { ApplicationTypeCodec.write(emptyList(), it) }.toByteArray()
        bytes[7] = (ApplicationTypeCodec.VERSION + 1).toByte()

        expectThat(ApplicationTypeCodec.read(ByteArrayInputStream(bytes), source)).isNull()
    }

    @Test
    fun `parsed types are read back by the next run`() {
        val source = jar()
        val name = IndexedClassfileSource::class.java.internalName()

        val first = IndexedClassfileSource(source, cache)
        val parsed = first.type(name)!!
        first.save()

        expectThat(entries()).get { size }.isEqualTo(1)
        expectThat(cache.read(source)).isNotNull().get { map { it.name } }.containsExactlyInAnyOrder(name)

        val written = entries().single().lastModified()

        val second = IndexedClassfileSource(source, cache)
        expectSame(second.type(name)!!, parsed)

        // nothing new was parsed, so the entry is not rewritten
        second.save()
        expectThat(entries().single().lastModified()).isEqualTo(written)

        // types that were not cached are parsed and added to the entry
        val other = ApplicationTypeCodec::class.java.internalName()
        expectThat(second.type(other)).isNotNull()
        second.save()

        expectThat(cache.read(source)).isNotNull().get { map { it.name } }.containsExactlyInAnyOrder(name, other)
    }

    @Test
    fun `an archive that changed is parsed again`() {
        val source = jar()

        IndexedClassfileSource(source, cache).apply { type(names.first()) }.save()

        source.file.setLastModified(source.file.lastModified() - 10_000)

        expectThat(cache.read(source)).isNull()
    }

    @Test
    fun `an unreadable entry is treated as missing and replaced`() {
        val source = jar()
        val name = IndexedClassfileSource::class.java.internalName()

        IndexedClassfileSource(source, cache).apply { type(name) }.save()
        entries().single().writeBytes(byteArrayOf(1, 2, 3))

        expectThat(cache.read(source)).isNull()

        val indexed = IndexedClassfileSource(source, cache)
        expectThat(indexed.type(name)).isNotNull()
        indexed.save()

        expectThat(cache.read(source)).isNotNull()
    }

    @Test
    fun `the outputs of the project are not cached`() {
        for (type in listOf(ClassfileSourceType.PROJECT, ClassfileSourceType.SUBPROJECT_DEPENDENCY)) {
            IndexedClassfileSource(jar("project.jar", type), cache).apply { type(names.first()) }.save()
        }

        expectThat(entries()).isEmpty()
    }

    @Test
    fun `entries that are not used are cleaned up`() {
        IndexedClassfileSource(jar(), cache).apply { type(names.first()) }.save()

        cache.cleanup()
        expectThat(entries()).get { size }.isEqualTo(1)

        entries().single().setLastModified(System.currentTimeMillis() - 40L * 24 * 3600 * 1000)

        cache.cleanup()
        expectThat(entries()).isEmpty()
    }
}

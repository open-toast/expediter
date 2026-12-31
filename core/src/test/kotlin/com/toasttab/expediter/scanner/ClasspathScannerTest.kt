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
import com.toasttab.expediter.types.ClassfileSourceType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.endsWith
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isLessThanOrEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message
import strikt.assertions.startsWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ClasspathScannerTest {
    @TempDir
    lateinit var dir: File

    private val entries = mapOf(
        "com/foo/A.class" to "A",
        "com/foo/A\$Inner.class" to "A.Inner",
        "B.class" to "B",
        "com/foo/package-info.class" to "ignored",
        "module-info.class" to "ignored",
        "META-INF/versions/9/com/foo/A.class" to "ignored",
        "com/foo/resource.txt" to "ignored"
    )

    private fun writeJar(out: OutputStream) {
        JarOutputStream(out, Manifest()).use { jar ->
            for ((name, content) in entries) {
                jar.putNextEntry(ZipEntry(name))
                jar.write(content.toByteArray())
                jar.closeEntry()
            }
        }
    }

    // the "parser" returns the contents of each class file
    private fun scan(file: File) = ClasspathScanner(listOf(ClassfileSource(file, ClassfileSourceType.UNKNOWN))).scan { stream, _ ->
        stream.readBytes().decodeToString()
    }

    @Test
    fun `scans class files in a jar`() {
        val jar = File(dir, "lib.jar")
        jar.outputStream().use(::writeJar)

        expectThat(scan(jar)).containsExactlyInAnyOrder("A", "A.Inner", "B")
    }

    @Test
    fun `scans class files in the classes jar of an aar`() {
        val aar = File(dir, "lib.aar")

        writeAar(aar)

        expectThat(scan(aar)).containsExactlyInAnyOrder("A", "A.Inner", "B")
    }

    private fun writeAar(aar: File) {
        ZipOutputStream(aar.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("classes.jar"))
            zip.write(ByteArrayOutputStream().also(::writeJar).toByteArray())
            zip.closeEntry()
        }
    }

    @Test
    fun `parsing failures name the offending class file`() {
        val jar = File(dir, "lib.jar")
        jar.outputStream().use(::writeJar)

        val aar = File(dir, "lib.aar")
        writeAar(aar)

        for (file in listOf(jar, aar)) {
            expectThrows<RuntimeException> {
                ClasspathScanner(listOf(ClassfileSource(file, ClassfileSourceType.UNKNOWN))).scan<String> { _, _ ->
                    throw IllegalStateException("malformed class")
                }
            }.message.isNotNull().startsWith("could not parse ").endsWith(".class")
        }
    }

    @Test
    fun `scans multiple sources in their order`() {
        val sources = (1..50).map { i ->
            val jar = File(dir, "lib$i.jar")

            JarOutputStream(jar.outputStream(), Manifest()).use {
                it.putNextEntry(ZipEntry("com/foo/A$i.class"))
                it.write("A$i".toByteArray())
                it.closeEntry()
            }

            ClassfileSource(jar, ClassfileSourceType.UNKNOWN)
        }

        val scanned = ClasspathScanner(sources).scan { stream, _ -> stream.readBytes().decodeToString() }

        expectThat(scanned).isEqualTo((1..50).map { "A$it" })
    }

    @Test
    fun `parsing failures of one of multiple sources name the offending class file`() {
        val sources = (1..10).map { i ->
            val jar = File(dir, "lib$i.jar")
            jar.outputStream().use(::writeJar)

            ClassfileSource(jar, ClassfileSourceType.UNKNOWN)
        }

        expectThrows<RuntimeException> {
            ClasspathScanner(sources).scan<String> { _, source ->
                if (source.file.name == "lib7.jar") throw IllegalStateException("malformed class") else ""
            }
        }.message.isNotNull().startsWith("could not parse ").endsWith(".class")
    }

    private fun jars(count: Int) = (1..count).map { i ->
        val jar = File(dir, "lib$i.jar")
        jar.outputStream().use(::writeJar)

        ClassfileSource(jar, ClassfileSourceType.UNKNOWN)
    }

    @Test
    fun `scans on the calling thread when the parallelism is 1`() {
        val threads = ClasspathScanner(jars(10), parallelism = 1).scan { _, _ -> Thread.currentThread() }

        expectThat(threads.toSet()).isEqualTo(setOf(Thread.currentThread()))
    }

    @Test
    fun `scans on no more threads than the parallelism`() {
        val threads = ClasspathScanner(jars(50), parallelism = 2).scan { _, _ -> Thread.currentThread() }

        expectThat(threads.toSet().size).isLessThanOrEqualTo(2)
    }

    @Test
    fun `rejects a parallelism that is not positive`() {
        expectThrows<IllegalArgumentException> {
            ClasspathScanner(jars(2), parallelism = 0).scan { _, _ -> "" }
        }
    }

    @Test
    fun `scans class files in a directory`() {
        for ((name, content) in entries.filterKeys { !it.startsWith("META-INF") }) {
            File(dir, "classes/$name").apply { parentFile.mkdirs() }.writeText(content)
        }

        expectThat(scan(File(dir, "classes"))).containsExactlyInAnyOrder("A", "A.Inner", "B")
    }

    @Test
    fun `ignores aars without classes and unknown files`() {
        val aar = File(dir, "empty.aar")

        ZipOutputStream(aar.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.closeEntry()
        }

        expectThat(scan(aar)).isEmpty()
        expectThat(scan(File(dir, "lib.txt").apply { writeText("") })).isEmpty()
    }
}

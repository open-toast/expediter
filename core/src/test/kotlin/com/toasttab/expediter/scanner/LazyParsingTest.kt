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

import com.toasttab.expediter.Expediter
import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.provider.ClasspathApplicationTypesProvider
import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.containsExactly
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.endsWith
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isNull
import strikt.assertions.isSameInstanceAs
import strikt.assertions.startsWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LazyParsingTest {
    @TempDir
    lateinit var dir: File

    // a class with a field of each of the given types
    private fun classFile(name: String, vararg references: String) = ClassWriter(0).run {
        visit(Opcodes.V11, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null)

        references.forEachIndexed { i, type ->
            visitField(Opcodes.ACC_PUBLIC, "f$i", "L$type;", null, null).visitEnd()
        }

        visitEnd()
        toByteArray()
    }

    private fun writeJar(out: OutputStream, entries: Map<String, ByteArray>) {
        JarOutputStream(out, Manifest()).use { jar ->
            for ((name, content) in entries) {
                jar.putNextEntry(ZipEntry(name))
                jar.write(content)
                jar.closeEntry()
            }
        }
    }

    private fun jar(name: String, entries: Map<String, ByteArray>, type: ClassfileSourceType = ClassfileSourceType.EXTERNAL_DEPENDENCY): ClassfileSource {
        val file = File(dir, name)
        file.outputStream().use { writeJar(it, entries) }
        return ClassfileSource(file, type)
    }

    private val entries = mapOf(
        "lib/A.class" to classFile("lib/A", "lib/B"),
        "lib/B.class" to classFile("lib/B"),
        "lib/Unused.class" to classFile("lib/Unused", "lib/Missing"),
        "lib/package-info.class" to byteArrayOf(),
        "lib/resource.txt" to byteArrayOf()
    )

    @Test
    fun `a jar is indexed without parsing its classes`() {
        // B is not a valid class file, which goes unnoticed until it is needed
        val indexed = IndexedClassfileSource(jar("lib.jar", entries + ("lib/B.class" to byteArrayOf(1, 2, 3))))

        expectThat(indexed.names).containsExactly("lib/A", "lib/B", "lib/Unused")
        expectThat(indexed.type("lib/A")).isNotNull().get { name }.isEqualTo("lib/A")
        expectThat(indexed.type("lib/A")).isSameInstanceAs(indexed.type("lib/A"))
        expectThat(indexed.type("lib/Other")).isNull()

        expectThrows<RuntimeException> { indexed.type("lib/B") }
            .get { message }.isNotNull().startsWith("could not parse ").endsWith("lib/B.class")
    }

    @Test
    fun `a class directory is indexed by the paths of its class files`() {
        for ((name, content) in entries) {
            File(dir, "classes/$name").apply { parentFile.mkdirs() }.writeBytes(content)
        }

        val indexed = IndexedClassfileSource(ClassfileSource(File(dir, "classes"), ClassfileSourceType.PROJECT))

        expectThat(indexed.names).containsExactlyInAnyOrder("lib/A", "lib/B", "lib/Unused")
        expectThat(indexed.type("lib/B")).isNotNull().get { source.type }.isEqualTo(ClassfileSourceType.PROJECT)
    }

    @Test
    fun `the classes of an aar are parsed up front`() {
        val aar = File(dir, "lib.aar")

        ZipOutputStream(aar.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.jar"))
            zip.write(ByteArrayOutputStream().also { writeJar(it, entries) }.toByteArray())
            zip.closeEntry()
        }

        val indexed = IndexedClassfileSource(ClassfileSource(aar, ClassfileSourceType.EXTERNAL_DEPENDENCY))

        expectThat(indexed.names).containsExactlyInAnyOrder("lib/A", "lib/B", "lib/Unused")
        expectThat(indexed.type("lib/A")).isNotNull()
    }

    @Test
    fun `a class file that is not at the path of its type is ignored`() {
        val indexed = IndexedClassfileSource(jar("lib.jar", mapOf("elsewhere/A.class" to classFile("lib/A"))))

        expectThat(indexed.type("elsewhere/A")).isNull()
        expectThat(indexed.type("lib/A")).isNull()
    }

    private val platform = InMemoryPlatformTypeProvider(
        listOf(
            TypeParsers.typeDescriptor(
                ClassWriter(0).run {
                    visit(Opcodes.V11, Opcodes.ACC_PUBLIC, "java/lang/Object", null, null, null)
                    visitEnd()
                    toByteArray()
                }.inputStream()
            )
        )
    )

    private fun sources() = listOf(
        jar("app.jar", mapOf("app/Main.class" to classFile("app/Main", "lib/A")), ClassfileSourceType.PROJECT),
        jar("lib.jar", entries),
        jar("copy.jar", entries)
    )

    @Test
    fun `lazy and eager containers report the same issues`() {
        val sources = sources()

        val eager = ApplicationTypeContainer.create(ClasspathApplicationTypesProvider(sources).types())
        val lazy = ApplicationTypeContainer.lazy(sources)

        expectThat(lazy.names).isEqualTo(eager.names)
        expectThat(lazy.duplicates.toSet()).isEqualTo(eager.duplicates.toSet())
        expectThat(lazy.appTypes.keys).isEqualTo(eager.appTypes.keys)

        for (selector in listOf(RootSelector.All, RootSelector.ProjectClasses)) {
            expectThat(Expediter(Ignore.NOTHING, ApplicationTypeContainer.lazy(sources), platform, selector).findIssues())
                .isEqualTo(Expediter(Ignore.NOTHING, eager, platform, selector).findIssues())
        }
    }

    @Test
    fun `types that are not reachable from the roots are not parsed`() {
        // the unreachable class is not a valid class file
        val sources = listOf(
            jar("app.jar", mapOf("app/Main.class" to classFile("app/Main", "lib/A")), ClassfileSourceType.PROJECT),
            jar("lib.jar", entries + ("lib/Unused.class" to byteArrayOf(1, 2, 3)))
        )

        val issues = Expediter(Ignore.NOTHING, ApplicationTypeContainer.lazy(sources), platform, RootSelector.ProjectClasses).findIssues()

        expectThat(issues).isEqualTo(emptySet<Issue>())
    }

    @Test
    fun `a selector that cannot tell roots by their source sees all types`() {
        val selector = object : RootSelector {
            override fun isRoot(type: ApplicationType) = type.name == "lib/Unused"
        }

        val issues = Expediter(Ignore.NOTHING, ApplicationTypeContainer.lazy(sources()), platform, selector).findIssues()

        expectThat(issues.filterIsInstance<Issue.MissingType>()).containsExactly(Issue.MissingType("lib/Unused", "lib/Missing"))
    }
}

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

package com.toasttab.expediter.cli

import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.parse
import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.issue.IssueReport
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import strikt.api.expectThat
import strikt.assertions.any
import strikt.assertions.contains
import strikt.assertions.doesNotContain
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isNotEmpty
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import kotlin.io.path.inputStream

class ExpediterCliCommandIntegrationTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `run on self`() {
        val output = dir.resolve("expediter.json")

        val libraryArgs = System.getProperty("libraries").split(File.pathSeparatorChar).flatMap {
            listOf("--libraries", it)
        }

        ExpediterCliCommand().main(
            listOf("check") + libraryArgs + listOf(
                "--project-classes", System.getProperty("classes"),
                "--output", output.toString(),
                "--boot-jvm-version", "8"
            )
        )

        val report = output.inputStream().use {
            IssueReport.fromJson(it)
        }

        expectThat(report.issues).contains(
            // the module system was introduced in Java 9
            Issue.MissingType(
                caller = "com/toasttab/expediter/provider/JvmTypeProvider\$SystemModulesTypeProvider",
                target = "java/lang/module/ModuleFinder"
            )
        )
    }

    @Test
    fun `run on self with provided libraries`() {
        val output = dir.resolve("expediter.json")

        val libraryArgs = System.getProperty("libraries").split(File.pathSeparatorChar).flatMap {
            listOf("--provided-libraries", it)
        }

        ExpediterCliCommand().main(
            listOf("check") + libraryArgs + listOf(
                "--project-classes", System.getProperty("classes"),
                "--output", output.toString(),
                "--boot-jvm-version", "8",
                "--parallelism", "1"
            )
        )

        val report = output.inputStream().use {
            IssueReport.fromJson(it)
        }

        // provided libraries resolve the references of the project classes but are not inspected themselves
        expectThat(report.issues).isEmpty()
    }

    @Test
    fun `run on self with boot libraries`() {
        val output = dir.resolve("expediter.json")

        val libraryArgs = System.getProperty("libraries").split(File.pathSeparatorChar).flatMap {
            listOf("--boot-libraries", it)
        }

        ExpediterCliCommand().main(
            listOf("check") + libraryArgs + listOf(
                "--project-classes", System.getProperty("classes"),
                "--output", output.toString(),
                "--boot-jvm-version", "8"
            )
        )

        val report = output.inputStream().use {
            IssueReport.fromJson(it)
        }

        // libraries on the boot classpath resolve the references of the project classes but are not inspected themselves
        expectThat(report.issues).isEmpty()
    }

    @Test
    fun `deprecated platform options still work`() {
        val jvmOutput = dir.resolve("expediter-jvm.json")
        val descriptorsOutput = dir.resolve("expediter-descriptors.json")

        val libraryArgs = System.getProperty("libraries").split(File.pathSeparatorChar).flatMap {
            listOf("--libraries", it)
        }

        val sourceArgs = listOf("check") + libraryArgs + listOf("--project-classes", System.getProperty("classes"))

        ExpediterCliCommand().main(sourceArgs + listOf("--output", jvmOutput.toString(), "--jvm-platform", "8"))

        ExpediterCliCommand().main(
            sourceArgs + listOf(
                "--output", descriptorsOutput.toString(),
                "--platform-descriptors", System.getProperty("android-descriptors")
            )
        )

        expectThat(jvmOutput.inputStream().use { IssueReport.fromJson(it) }.issues).contains(
            Issue.MissingType(
                caller = "com/toasttab/expediter/provider/JvmTypeProvider\$SystemModulesTypeProvider",
                target = "java/lang/module/ModuleFinder"
            )
        )

        // android does not have the module system either
        expectThat(descriptorsOutput.inputStream().use { IssueReport.fromJson(it) }.issues).contains(
            Issue.MissingType(
                caller = "com/toasttab/expediter/provider/JvmTypeProvider\$SystemModulesTypeProvider",
                target = "java/lang/module/ModuleFinder"
            )
        )
    }

    @Test
    fun `deprecated print option still works`() {
        val captured = ByteArrayOutputStream()

        ExpediterCliCommand(stdout = PrintStream(captured)).main(
            arrayOf(
                "print",
                "--platform-descriptors",
                System.getProperty("android-descriptors")
            )
        )

        expectThat(captured.toString(Charsets.UTF_8)).contains("public final class android.Manifest")
    }

    @Test
    fun `run on self with descriptors`() {
        val output = dir.resolve("expediter.json")

        val libraryArgs = System.getProperty("libraries").split(File.pathSeparatorChar).flatMap {
            listOf("--libraries", it)
        }

        ExpediterCliCommand().main(
            listOf("check") + libraryArgs + listOf(
                "--project-classes", System.getProperty("classes"),
                "--output", output.toString(),
                "--boot-descriptors", System.getProperty("android-descriptors")
            )
        )

        val report = output.inputStream().use {
            IssueReport.fromJson(it)
        }

        expectThat(report.issues).contains(
            Issue.MissingMember(
                "com/toasttab/expediter/types/InspectedTypes",
                MemberAccess.MethodAccess(
                    "java/util/concurrent/ConcurrentMap",
                    ref = MemberSymbolicReference(
                        "computeIfAbsent",
                        "(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"
                    ),
                    accessType = MethodAccessType.INTERFACE
                )
            )
        )
    }

    @Test
    fun `run on android library`() {
        val output = dir.resolve("expediter.json")

        main(
            arrayOf(
                "check",
                "--project-classes",
                System.getProperty("android-libraries"),
                "--output",
                output.toString(),
                "--boot-jvm-version",
                "11"
            )
        )

        val report = output.inputStream().use {
            IssueReport.fromJson(it)
        }

        expectThat(report.issues).contains(
            Issue.MissingType(
                caller = "timber/log/Timber\$DebugTree",
                target = "android/util/Log"
            )
        )
    }

    @Test
    fun `print descriptors`() {
        val captured = ByteArrayOutputStream()

        ExpediterCliCommand(stdout = PrintStream(captured)).main(
            arrayOf(
                "print",
                "--descriptors",
                System.getProperty("android-descriptors")
            )
        )

        val printed = captured.toString(Charsets.UTF_8)

        expectThat(printed).contains("public final class android.Manifest")
        expectThat(printed).contains("public void <init>()")
    }

    @Test
    fun `describe project`() {
        val output = dir.resolve("descriptors.bin.gz")

        main(
            arrayOf(
                "describe",
                "--project-classes",
                System.getProperty("classes"),
                "--output",
                output.toString(),
                "--project-name",
                "self"
            )
        )

        val descriptors = GZIPInputStream(output.inputStream().buffered()).use {
            TypeDescriptors.deserialize(it)
        }

        expectThat(descriptors.description).isEqualTo("self")
        expectThat(descriptors.types).isNotEmpty()
        expectThat(descriptors.types).any {
            get { name }.isEqualTo("com/toasttab/expediter/cli/ExpediterCliCommand")
        }

        val captured = ByteArrayOutputStream()

        ExpediterCliCommand(stdout = PrintStream(captured)).main(
            arrayOf(
                "print",
                "--descriptors",
                output.toString()
            )
        )

        expectThat(captured.toString(Charsets.UTF_8))
            .contains("class com.toasttab.expediter.cli.ExpediterCliCommand")
    }

    @Test
    fun `check mode honours ignores file`() {
        val ignoresFile = dir.resolve("ignores.json").toFile()
        val ignoredReport = IssueReport(
            "project",
            listOf(
                Issue.MissingType(
                    caller = "timber/log/Timber\$DebugTree",
                    target = "android/util/Log"
                )
            )
        )
        ignoresFile.outputStream().buffered().use { ignoredReport.toJson(it) }

        val output = dir.resolve("expediter.json")

        main(
            arrayOf(
                "check",
                "--project-classes",
                System.getProperty("android-libraries"),
                "--output",
                output.toString(),
                "--boot-jvm-version",
                "11",
                "--ignores-files",
                ignoresFile.absolutePath
            )
        )

        val report = output.inputStream().use { IssueReport.fromJson(it) }

        expectThat(report.issues).doesNotContain(
            Issue.MissingType(
                caller = "timber/log/Timber\$DebugTree",
                target = "android/util/Log"
            )
        )
    }

    @Test
    fun `print mode requires descriptors`() {
        assertThrows<CliktError> {
            ExpediterCliCommand().parse(arrayOf("print"))
        }
    }

    @Test
    fun `describe mode requires output`() {
        assertThrows<CliktError> {
            ExpediterCliCommand().parse(
                arrayOf(
                    "describe",
                    "--project-classes",
                    System.getProperty("classes")
                )
            )
        }
    }

    @Test
    fun `describe mode requires at least one source`() {
        val output = dir.resolve("descriptors.bin.gz")

        val error = assertThrows<IllegalStateException> {
            ExpediterCliCommand().parse(
                arrayOf(
                    "describe",
                    "--output",
                    output.toString()
                )
            )
        }

        expectThat(error.message!!).contains("Must specify at least one")
    }

    @Test
    fun `check mode requires output`() {
        assertThrows<CliktError> {
            ExpediterCliCommand().parse(
                arrayOf(
                    "check",
                    "--project-classes",
                    System.getProperty("classes"),
                    "--boot-jvm-version",
                    "8"
                )
            )
        }
    }

    @Test
    fun `check mode requires a boot classpath`() {
        val output = dir.resolve("expediter.json")

        val error = assertThrows<IllegalStateException> {
            ExpediterCliCommand().parse(
                arrayOf(
                    "check",
                    "--project-classes",
                    System.getProperty("classes"),
                    "--output",
                    output.toString()
                )
            )
        }

        expectThat(error.message!!).contains("Must specify the boot classpath")
    }
}

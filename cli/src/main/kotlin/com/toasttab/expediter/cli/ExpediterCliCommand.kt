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

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.deprecated
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.int
import com.toasttab.expediter.Expediter
import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.IssueOrder
import com.toasttab.expediter.issue.IssueReport
import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import com.toasttab.expediter.provider.JvmTypeProvider
import com.toasttab.expediter.provider.PlatformTypeLayers
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.provider.PlatformTypeProviderChain
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.scanner.ClasspathScanner
import com.toasttab.expediter.scanner.PersistentTypeCache
import com.toasttab.expediter.scanner.defaultParallelism
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import java.io.File
import java.io.PrintStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class SourcesOptions : OptionGroup("Source Options") {
    val projectClasses: List<String> by option().multiple()
    val libraries: List<String> by option().multiple()

    fun sources(): List<ClassfileSource> =
        projectClasses.map { ClassfileSource(File(it), ClassfileSourceType.PROJECT) } +
            libraries.map { ClassfileSource(File(it), ClassfileSourceType.EXTERNAL_DEPENDENCY) }
}

private fun readDescriptors(file: File): TypeDescriptors =
    GZIPInputStream(file.inputStream().buffered()).use {
        TypeDescriptors.deserialize(it)
    }

private fun CliktCommand.warnDeprecated(option: String, replacement: String) {
    echo("WARNING: $option is deprecated, use $replacement", err = true)
}

class ExpediterCliCommand(
    stdout: PrintStream = System.out
) : CliktCommand() {
    init {
        subcommands(CheckCommand(), PrintCommand(stdout), DescribeCommand())
    }

    override fun run() = Unit
}

class CheckCommand : CliktCommand(name = "check") {
    private val sources by SourcesOptions()
    private val output: String by option(help = "Output file for the issue report").required()
    private val ignoresFiles: List<String> by option().multiple()
    private val bootJvmVersion: Int? by option(
        help = "Version of the JVM, the APIs of which are the boot classpath"
    ).int()
    private val bootLibraries: List<String> by option(
        help = "Library on the boot classpath, e.g. android.jar"
    ).multiple()
    private val bootDescriptors: List<String> by option(
        help = "Gzipped TypeDescriptors proto file of the boot classpath"
    ).multiple()
    private val jvmPlatform: Int? by option(help = "Deprecated, use --boot-jvm-version")
        .int()
        .deprecated(null)
    private val platformDescriptors: String? by option(help = "Deprecated, use --boot-descriptors")
        .deprecated(null)
    private val providedLibraries: List<String> by option(
        help = "Library that the runtime environment provides; its classes are not inspected"
    ).multiple()
    private val providedDescriptors: List<String> by option(
        help = "Gzipped TypeDescriptors proto file of libraries that the runtime environment provides"
    ).multiple()
    private val projectName: String by option().default("project")
    private val parallelism: Int by option(
        help = "Number of threads that parse class files and inspect types, the number of available processors by default"
    ).int().default(defaultParallelism())

    private val cacheDir: String? by option(
        help = "Directory that keeps the parsed classes of libraries between runs; they are parsed again every time by default"
    )

    private fun ignores() = ignoresFiles.flatMap {
        File(it).inputStream().use {
            IssueReport.fromJson(it).issues
        }
    }.toSet()

    private fun libraries(libraries: List<String>): List<PlatformTypeProvider> = if (libraries.isEmpty()) {
        emptyList()
    } else {
        val sources = libraries.map { ClassfileSource(File(it), ClassfileSourceType.EXTERNAL_DEPENDENCY) }

        listOf(InMemoryPlatformTypeProvider(ClasspathScanner(sources, parallelism).scan { stream, _ -> TypeParsers.typeDescriptor(stream) }))
    }

    private fun descriptors(descriptors: List<String>): List<PlatformTypeProvider> =
        descriptors.map { InMemoryPlatformTypeProvider(readDescriptors(File(it)).types) }

    private fun boot(): PlatformTypeProvider {
        if (jvmPlatform != null) {
            warnDeprecated("--jvm-platform", "--boot-jvm-version")
        }

        if (platformDescriptors != null) {
            warnDeprecated("--platform-descriptors", "--boot-descriptors")
        }

        val jvm = listOfNotNull(bootJvmVersion ?: jvmPlatform).map(JvmTypeProvider::forTarget)
        val providers = jvm + libraries(bootLibraries) + descriptors(bootDescriptors + listOfNotNull(platformDescriptors))

        if (providers.isEmpty()) {
            error("Must specify the boot classpath with --boot-jvm-version, --boot-libraries, or --boot-descriptors")
        }

        return PlatformTypeProviderChain(providers)
    }

    private fun provided(): PlatformTypeProvider =
        PlatformTypeProviderChain(libraries(providedLibraries) + descriptors(providedDescriptors))

    override fun run() {
        val cache = cacheDir?.let { PersistentTypeCache(File(it)) }
        val appTypes = ApplicationTypeContainer.lazy(sources.sources(), parallelism, cache)

        val issues = Expediter(
            ignore = Ignore.SpecificIssues(ignores()),
            appTypes = appTypes,
            platform = PlatformTypeLayers(boot = boot(), provided = provided()),
            rootSelector = RootSelector.ProjectClasses
        ).findIssues(parallelism)

        if (cache != null) {
            appTypes.save(parallelism)
            cache.cleanup()
        }

        val issueReport = IssueReport(
            projectName,
            issues.sortedWith(IssueOrder.TYPE)
        )

        issueReport.issues.forEach {
            System.err.println(it)
        }

        File(output).outputStream().buffered().use {
            issueReport.toJson(it)
        }
    }
}

class PrintCommand(private val stdout: PrintStream) : CliktCommand(name = "print") {
    private val descriptors: String? by option(help = "Gzipped TypeDescriptors proto file")
    private val platformDescriptors: String? by option(help = "Deprecated, use --descriptors")
        .deprecated(null)

    override fun run() {
        if (platformDescriptors != null) {
            warnDeprecated("--platform-descriptors", "--descriptors")
        }

        val file = descriptors ?: platformDescriptors ?: throw UsageError("Must specify --descriptors")

        SignaturePrinter.print(readDescriptors(File(file)), stdout)
    }
}

class DescribeCommand : CliktCommand(name = "describe") {
    private val sources by SourcesOptions()
    private val output: String by option(help = "Output file for the type descriptors").required()
    private val projectName: String by option().default("project")

    override fun run() {
        val classfileSources = sources.sources()

        if (classfileSources.isEmpty()) {
            error("Must specify at least one --project-classes or --libraries")
        }

        val types = ClasspathScanner(classfileSources)
            .scan { stream, _ -> TypeParsers.typeDescriptor(stream) }
            .sortedBy { it.name }

        val descriptors = TypeDescriptors {
            description = projectName
            this.types = types
        }

        File(output).outputStream().buffered().use { fileOut ->
            GZIPOutputStream(fileOut).use { gzip ->
                descriptors.serialize(gzip)
            }
        }
    }
}

fun main(args: Array<String>) = ExpediterCliCommand().main(args)

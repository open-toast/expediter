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

package com.toasttab.expediter.gradle

import com.toasttab.expediter.Expediter
import com.toasttab.expediter.gradle.config.RootType
import com.toasttab.expediter.gradle.service.ApplicationTypeCache
import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.IssueOrder
import com.toasttab.expediter.issue.IssueReport
import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.provider.PlatformTypeProviderChain
import com.toasttab.expediter.scanner.ClasspathScanner
import com.toasttab.expediter.sniffer.AnimalSnifferParser
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import protokt.v1.toasttab.expediter.v1.TypeDescriptors
import java.util.zip.GZIPInputStream
import javax.inject.Inject

// Class files and jars are declared as classpath inputs, so that the task can be reused from the build cache
// across checkouts and machines: only their contents and order matter, not their absolute paths.
@CacheableTask
abstract class ExpediterTask @Inject constructor(objects: ObjectFactory) : DefaultTask(), TaskWithProjectOutputs {
    @get:Internal
    internal val applicationSources: ListProperty<ClassfileSource> = objects.listProperty(ClassfileSource::class.java)

    @get:Internal
    internal val platformSources: ListProperty<ClassfileSource> = objects.listProperty(ClassfileSource::class.java)

    @get:Classpath
    abstract override val projectOutputFiles: ListProperty<RegularFile>

    @get:Classpath
    abstract override val projectOutputDirs: ListProperty<Directory>

    /**
     * Class directories of the source sets of this project that are part of the application.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val sourceSetOutputs: ConfigurableFileCollection

    @get:Internal
    abstract val cache: Property<ApplicationTypeCache>

    @get:Classpath
    abstract val applicationArtifacts: ConfigurableFileCollection

    @get:Classpath
    abstract val platformArtifacts: ConfigurableFileCollection

    @get:Classpath
    abstract val files: ConfigurableFileCollection

    fun artifactCollection(artifactCollection: ArtifactCollection) {
        applicationArtifacts.from(artifactCollection.artifactFiles)
        applicationSources.addAll(artifactCollection.toClassfileSources())
    }

    fun platformArtifactCollection(artifactCollection: ArtifactCollection) {
        platformArtifacts.from(artifactCollection.artifactFiles)
        platformSources.addAll(artifactCollection.toClassfileSources())
    }

    @get:OutputFile
    abstract val report: RegularFileProperty

    @Input
    lateinit var ignore: Ignore

    @Input
    @Optional
    var jvmVersion: Int? = null

    /**
     * The Java version that the project is compiled for, if known. It is used as the platform
     * when no platform APIs are configured.
     */
    @get:Internal
    abstract val inferredJvmVersion: Property<Int>

    /**
     * The Java version whose APIs are used as the platform when no platform APIs are configured: the version that
     * the project is compiled for or, if it is unknown, the version of the JVM that runs the build.
     *
     * It is an input only if it is actually used, so that changing it does not invalidate the checks
     * that have an explicitly configured platform.
     */
    @get:Input
    @get:Optional
    val defaultJvmVersion: Int?
        get() = if (hasNoPlatform()) inferredJvmVersion.getOrElse(Runtime.version().feature()) else null

    private fun hasNoPlatform() =
        jvmVersion == null && animalSnifferSignatures.isEmpty && typeDescriptors.isEmpty && platformArtifacts.isEmpty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val animalSnifferSignatures: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val typeDescriptors: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val ignoreFiles: ConfigurableFileCollection

    @Input
    var failOnIssues: Boolean = false

    @Input
    var roots: RootType = RootType.ALL

    @get:Input
    abstract val projectName: Property<String>

    /**
     * Class file sources under this directory are reported by their paths relative to it.
     */
    @get:Internal
    abstract val rootProjectDirectory: DirectoryProperty

    @TaskAction
    fun execute() {
        val providers = mutableListOf<PlatformTypeProvider>()

        defaultJvmVersion?.let {
            if (inferredJvmVersion.isPresent) {
                logger.info("No platform APIs specified, using the APIs of Java {}, which the project is compiled for.", it)
            } else {
                logger.warn("No platform APIs specified, falling back to the APIs of Java {}, which runs this build.", it)
            }
        }

        (jvmVersion ?: defaultJvmVersion)?.let {
            providers.add(cache.get().jvmPlatform(it))
        }

        val platformSourcesList = platformSources.get().toSet()
        val applicationSourcesList = applicationSources.get().toSet()

        if (platformSourcesList.isNotEmpty()) {
            providers.add(
                InMemoryPlatformTypeProvider(
                    ClasspathScanner(platformSourcesList).scan { i, _ -> TypeParsers.typeDescriptor(i) }
                )
            )
        }

        for (signaturesFile in animalSnifferSignatures) {
            signaturesFile.inputStream().buffered().use {
                providers.add(InMemoryPlatformTypeProvider(AnimalSnifferParser.parse(it)))
            }
        }

        for (descriptorFile in typeDescriptors) {
            GZIPInputStream(descriptorFile.inputStream().buffered()).use {
                providers.add(InMemoryPlatformTypeProvider(TypeDescriptors.deserialize(it).types))
            }
        }

        val ignores = ignoreFiles.flatMap { f ->
            f.inputStream().buffered().use { s ->
                IssueReport.fromJson(s).issues
            }
        }.toSet()

        // When a type is duplicated, the first occurrence is the one that is inspected. Project classes
        // go first, as they do on a typical runtime classpath, so that they win over their duplicates in dependencies.
        val typeSources = linkedSetOf<ClassfileSource>().apply {
            addAll(sourceSetOutputs.map { ClassfileSource(it, ClassfileSourceType.PROJECT) })
            addAll(projectOutputDirs.sources())
            addAll(projectOutputFiles.sources())
            addAll(applicationSourcesList)
            addAll(files.sources())
        }.map { it.namedRelativeTo(rootProjectDirectory.get().asFile) }

        logger.info("type sources = {}", typeSources)

        val issues = Expediter(
            Ignore.Or(ignore, Ignore.SpecificIssues(ignores)),
            cache.get().resolve(typeSources),
            PlatformTypeProviderChain(providers),
            roots.selector,
        ).findIssues().sortedWith(IssueOrder.CALLER)

        val issueReport = IssueReport(
            projectName.get(),
            issues
        )

        for (issue in issueReport.issues) {
            logger.warn("{}", issue)
        }

        val reportFile = report.get().asFile

        reportFile.outputStream().buffered().use {
            issueReport.toJson(it)
        }

        if (failOnIssues && issueReport.issues.isNotEmpty()) {
            throw GradleException("Found compatibility issues, see $reportFile")
        }
    }
}

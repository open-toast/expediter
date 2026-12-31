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
import com.toasttab.expediter.provider.PlatformTypeLayers
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.provider.PlatformTypeProviderChain
import com.toasttab.expediter.provider.VersionedPlatformTypeLayers
import com.toasttab.expediter.provider.VersionedTypeDescriptors
import com.toasttab.expediter.scanner.ClasspathScanner
import com.toasttab.expediter.sniffer.AnimalSnifferParser
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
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
    internal val bootSources: ListProperty<ClassfileSource> = objects.listProperty(ClassfileSource::class.java)

    @get:Internal
    internal val providedSources: ListProperty<ClassfileSource> = objects.listProperty(ClassfileSource::class.java)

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

    /**
     * Jars that make up the boot classpath, e.g. `android.jar`.
     */
    @get:Classpath
    abstract val bootArtifacts: ConfigurableFileCollection

    /**
     * Jars of the libraries that the runtime environment provides. Their classes are not inspected.
     */
    @get:Classpath
    abstract val providedArtifacts: ConfigurableFileCollection

    @get:Classpath
    abstract val files: ConfigurableFileCollection

    fun artifactCollection(artifactCollection: ArtifactCollection) {
        applicationArtifacts.from(artifactCollection.artifactFiles)
        applicationSources.addAll(artifactCollection.toClassfileSources())
    }

    fun bootArtifactCollection(artifactCollection: ArtifactCollection) {
        bootArtifacts.from(artifactCollection.artifactFiles)
        bootSources.addAll(artifactCollection.toClassfileSources())
    }

    fun providedArtifactCollection(artifactCollection: ArtifactCollection) {
        providedArtifacts.from(artifactCollection.artifactFiles)
        providedSources.addAll(artifactCollection.toClassfileSources())
    }

    @get:OutputFile
    abstract val report: RegularFileProperty

    @Input
    lateinit var ignore: Ignore

    @Input
    @Optional
    var jvmVersion: Int? = null

    /**
     * The version of the platform to check against, e.g. the Android API level, if the type descriptors describe
     * several versions. The code that declares to require a later version is checked against that version.
     */
    @Input
    @Optional
    var platformVersion: Int? = null

    /**
     * Whether the APIs of [defaultJvmVersion] are used when no boot classpath is configured.
     */
    @Input
    var defaultBoot: Boolean = true

    /**
     * The Java version that the project is compiled for, if known. It is used as the boot classpath
     * when none is configured.
     */
    @get:Internal
    abstract val inferredJvmVersion: Property<Int>

    /**
     * The Java version whose APIs are used as the boot classpath when none is configured: the version that
     * the project is compiled for or, if it is unknown, the version of the JVM that runs the build.
     *
     * It is an input only if it is actually used, so that changing it does not invalidate the checks
     * that have an explicitly configured boot classpath.
     */
    @get:Input
    @get:Optional
    val defaultJvmVersion: Int?
        get() = if (defaultBoot && hasNoBoot()) inferredJvmVersion.getOrElse(Runtime.version().feature()) else null

    private fun hasNoBoot() =
        jvmVersion == null && animalSnifferSignatures.isEmpty && typeDescriptors.isEmpty && bootArtifacts.isEmpty

    /**
     * Animal Sniffer signatures of the boot classpath.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val animalSnifferSignatures: ConfigurableFileCollection

    /**
     * Type descriptors of the boot classpath.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val typeDescriptors: ConfigurableFileCollection

    /**
     * Type descriptors of the classes that are on the boot classpath but are not its APIs. They take precedence
     * over provided and application classes of the same name but are not otherwise available to the application.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val hiddenTypeDescriptors: ConfigurableFileCollection

    /**
     * The artifact that [hiddenTypeDescriptors] are expected to come from. It may not exist.
     */
    @get:Internal
    abstract val expectedHiddenTypeDescriptors: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val providedAnimalSnifferSignatures: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val providedTypeDescriptors: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val ignoreFiles: ConfigurableFileCollection

    @Input
    var failOnIssues: Boolean = false

    @Input
    var roots: RootType = RootType.ALL

    @get:Input
    abstract val projectName: Property<String>

    private fun Collection<ClassfileSource>.toProviders(): List<PlatformTypeProvider> = if (isEmpty()) {
        emptyList()
    } else {
        listOf(InMemoryPlatformTypeProvider(ClasspathScanner(this).scan { i, _ -> TypeParsers.typeDescriptor(i) }))
    }

    private fun ConfigurableFileCollection.animalSnifferProviders() = map { signaturesFile ->
        signaturesFile.inputStream().buffered().use {
            InMemoryPlatformTypeProvider(AnimalSnifferParser.parse(it))
        }
    }

    /**
     * Type descriptors that either describe a single version of the platform or all of its [versions].
     */
    private class DescriptorSet(descriptors: TypeDescriptors) {
        private val versioned = if (VersionedTypeDescriptors.isVersioned(descriptors)) VersionedTypeDescriptors(descriptors) else null
        private val unversioned = if (versioned == null) InMemoryPlatformTypeProvider(descriptors.types) else null

        val versions: List<Int>? get() = versioned?.versions

        fun forVersion(version: Int): PlatformTypeProvider = versioned?.forVersion(version) ?: unversioned!!
    }

    private fun ConfigurableFileCollection.descriptorSets() = map { descriptorFile ->
        GZIPInputStream(descriptorFile.inputStream().buffered()).use {
            DescriptorSet(TypeDescriptors.deserialize(it))
        }
    }

    private fun List<DescriptorSet>.forVersion(version: Int) = map { it.forVersion(version) }

    @TaskAction
    fun execute() {
        val boot = mutableListOf<PlatformTypeProvider>()

        defaultJvmVersion?.let {
            if (inferredJvmVersion.isPresent) {
                logger.info("No boot classpath specified, using the APIs of Java {}, which the project is compiled for.", it)
            } else {
                logger.warn("No boot classpath specified, falling back to the APIs of Java {}, which runs this build.", it)
            }
        }

        (jvmVersion ?: defaultJvmVersion)?.let {
            boot.add(cache.get().jvmPlatform(it))
        }

        boot.addAll(bootSources.get().toSet().toProviders())
        boot.addAll(animalSnifferSignatures.animalSnifferProviders())

        val bootDescriptors = typeDescriptors.descriptorSets()
        val hiddenDescriptors = hiddenTypeDescriptors.descriptorSets()
        val providedDescriptors = providedTypeDescriptors.descriptorSets()

        if (expectedHiddenTypeDescriptors.isPresent && hiddenTypeDescriptors.isEmpty) {
            logger.warn(
                "{} is not available, so the libraries that are built into Android, such as commons-codec, are not accounted for. " +
                    "Use Gummy Bears 0.18.1 or later.",
                expectedHiddenTypeDescriptors.get()
            )
        }

        val provided = providedSources.get().toSet().toProviders() +
            providedAnimalSnifferSignatures.animalSnifferProviders()

        fun layers(version: Int) = PlatformTypeLayers(
            boot = PlatformTypeProviderChain(boot + bootDescriptors.forVersion(version)),
            hidden = PlatformTypeProviderChain(hiddenDescriptors.forVersion(version)),
            provided = PlatformTypeProviderChain(provided + providedDescriptors.forVersion(version))
        )

        val describedVersions = (bootDescriptors + hiddenDescriptors + providedDescriptors).mapNotNull { it.versions }

        val platform = if (describedVersions.isEmpty()) {
            VersionedPlatformTypeLayers.unversioned(layers(0))
        } else {
            val versions = describedVersions.reduce { all, next -> all.filter { it in next } }

            val version = platformVersion ?: throw GradleException(
                "The type descriptors describe versions $versions of the platform. " +
                    "Choose the version to check against, e.g. with boot { android { sdk = ${versions.firstOrNull()} } }."
            )

            if (version !in versions) {
                throw GradleException("The type descriptors do not describe version $version of the platform, only $versions.")
            }

            logger.info("Checking against version {} of the platform, described in versions {}", version, versions)

            VersionedPlatformTypeLayers(version, versions, ::layers)
        }

        val applicationSourcesList = applicationSources.get().toSet()

        val ignores = ignoreFiles.flatMap { f ->
            f.inputStream().buffered().use { s ->
                IssueReport.fromJson(s).issues
            }
        }.toSet()

        val typeSources = applicationSourcesList + files.sources() + projectOutputDirs.sources() + projectOutputFiles.sources() +
            sourceSetOutputs.map { ClassfileSource(it, ClassfileSourceType.PROJECT) }

        logger.info("type sources = {}", typeSources)

        val issues = Expediter(
            Ignore.Or(ignore, Ignore.SpecificIssues(ignores)),
            cache.get().resolve(typeSources),
            platform,
            roots.selector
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

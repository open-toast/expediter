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

package com.toasttab.expediter.gradle.config

import com.toasttab.expediter.gradle.ArtifactSelector
import com.toasttab.expediter.gradle.ExpediterTask
import com.toasttab.expediter.gradle.android.configureAndroidOutputs
import com.toasttab.expediter.gradle.service.ApplicationTypeCache
import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.newInstance
import org.gradle.kotlin.dsl.register

abstract class ExpediterExtension(
    private val project: Project,
    private val sharedCache: Provider<ApplicationTypeCache>
) {
    private val selector = ArtifactSelector(project)

    private val specs = mutableMapOf<CheckKey, ExpediterCheckSpec>()

    private val defaultChecks by lazy {
        check("default")
    }

    var failOnIssues: Boolean = false
        set(value) {
            defaultChecks.failOnIssues = value
        }

    fun application(configure: Action<ApplicationSpec>) {
        defaultChecks.application(configure)
    }

    fun boot(configure: Action<BootSpec>) {
        defaultChecks.boot(configure)
    }

    fun provided(configure: Action<ProvidedSpec>) {
        defaultChecks.provided(configure)
    }

    @Deprecated(ExpediterCheckSpec.PLATFORM_DEPRECATION)
    @Suppress("DEPRECATION")
    fun platform(configure: Action<PlatformSpec>) {
        defaultChecks.platform(configure)
    }

    fun ignore(configure: Action<IgnoreSpec>) {
        defaultChecks.ignore(configure)
    }

    private fun Project.sourceSet(sourceSet: String) = extensions.getByType<SourceSetContainer>().getByName(sourceSet)

    fun check(name: String, configure: Action<ExpediterCheckSpec>) {
        configure.execute(check(name))
    }

    private fun ExpediterTask.configureApplicationClasses(spec: ApplicationSpec) {
        for (conf in spec.configurations) {
            artifactCollection(selector.artifacts(conf))
        }

        for (file in spec.files) {
            files.from(file)
        }

        for (sourceSetName in spec.sourceSets) {
            // the file collection carries the dependencies on the tasks that produce the classes
            sourceSetOutputs.from(project.sourceSet(sourceSetName).output.classesDirs)
        }
    }

    private fun descriptors(artifact: String) = project.configurations.detachedConfiguration(project.dependencies.create(artifact))

    private fun ExpediterTask.configureBootClasses(spec: BootSpec) {
        jvmVersion = spec.jvmVersion

        // the default boot classpath, which is only used if the check does not configure one
        project.extensions.findByType<JavaPluginExtension>()?.let { java ->
            inferredJvmVersion.set(project.provider { project.compiledJvmVersion(java) })
        }

        spec.androidSpec.run {
            if (sdk != null) {
                // detached configurations, so that multiple checks can each resolve their own descriptors
                typeDescriptors.from(descriptors(artifact()))

                val hidden = hiddenArtifact()

                if (requiresApi) {
                    // The descriptors cover every API level, and each is looked at as of the API level that the code
                    // is checked against, so the libraries are wired up regardless of the API level.
                    platformVersion = sdk

                    if (libraries.isEmpty()) {
                        hiddenTypeDescriptors.from(descriptors(requireNotNull(hidden)))
                    } else {
                        typeDescriptors.from(descriptors(requireNotNull(hidden)))

                        for (library in libraryArtifacts()) {
                            providedTypeDescriptors.from(descriptors(library))
                        }
                    }
                } else if (hidden == null) {
                    for (library in libraryArtifacts()) {
                        providedTypeDescriptors.from(descriptors(library))
                    }
                } else if (libraries.isNotEmpty()) {
                    // At this API level, the shared libraries are a part of the boot classpath, but their classes are hidden.
                    // An application that requests the libraries can count on these classes at every API level.
                    typeDescriptors.from(descriptors(hidden))
                } else {
                    // older versions of the descriptors do not describe the hidden classes
                    hiddenTypeDescriptors.from(descriptors(hidden).incoming.artifactView { lenient(true) }.files)
                    expectedHiddenTypeDescriptors.set(hidden)
                }
            }
        }

        for (conf in spec.expediterConfigurations) {
            typeDescriptors.from(project.configurations.getByName(conf))
        }

        for (conf in spec.animalSnifferConfigurations) {
            animalSnifferSignatures.from(project.configurations.getByName(conf))
        }

        if (spec.jvmVersion != null && spec.androidSpec.sdk != null) {
            throw GradleException("Both jvmVersion and android.sdk are set. Configure multiple checks instead.")
        }

        for (conf in spec.configurations) {
            bootArtifactCollection(selector.artifacts(conf))
        }
    }

    private fun ExpediterTask.configureProvidedClasses(spec: ProvidedSpec, application: ApplicationSpec) {
        for (conf in spec.configurations) {
            providedArtifactCollection(selector.artifacts(conf))
        }

        for (conf in spec.expediterConfigurations) {
            providedTypeDescriptors.from(project.configurations.getByName(conf))
        }

        for (conf in spec.animalSnifferConfigurations) {
            providedAnimalSnifferSignatures.from(project.configurations.getByName(conf))
        }

        if (spec.dependencies) {
            if (application.configurations.isNotEmpty()) {
                throw GradleException(
                    "provided { dependencies() } treats the dependencies of the project as provided and cannot be combined " +
                        "with application { configuration(...) }."
                )
            }

            // the dependencies of android variants are added once the variants are known
            for (sourceSetName in application.sourceSets) {
                providedArtifactCollection(selector.artifacts(project.sourceSet(sourceSetName).runtimeClasspathConfigurationName))
            }
        }
    }

    /**
     * Before the boot classpath and provided libraries were told apart, a platform that only consisted of jars
     * replaced the default JVM APIs. The jars are now provided, but the default JVM APIs are still left out.
     */
    private fun ExpediterTask.configureLegacyPlatformClasses(spec: PlatformSpec) {
        for (conf in spec.configurations) {
            providedArtifactCollection(selector.artifacts(conf))
        }

        defaultBoot = spec.configurations.isEmpty()
    }

    /**
     * The Java version that the main classes of the project are compiled for: the `--release` flag
     * of the `compileJava` task, if set, or else the target compatibility of the java extension,
     * which follows the toolchain.
     */
    private fun Project.compiledJvmVersion(java: JavaPluginExtension): Int {
        val release = (tasks.findByName(JavaPlugin.COMPILE_JAVA_TASK_NAME) as? JavaCompile)?.options?.release?.orNull

        return release ?: java.targetCompatibility.majorVersion.toInt()
    }

    private fun check(name: String) = specs.computeIfAbsent(CheckKey(name)) { key ->
        project.objects.newInstance<ExpediterCheckSpec>().also { spec ->
            val task = project.tasks.register<ExpediterTask>(key.taskName) {
                usesService(sharedCache)
                cache.set(sharedCache)

                val application = spec.application.orDefaultIfEmpty(withDependencies = !spec.provided.dependencies)

                configureApplicationClasses(application)
                configureBootClasses(spec.boot)
                configureProvidedClasses(spec.provided, application)
                @Suppress("DEPRECATION")
                configureLegacyPlatformClasses(spec.platform)

                ignore = spec.ignoreSpec.buildIgnore()

                ignoreFiles.from(spec.ignoreSpec.files)

                report.set(project.layout.buildDirectory.file("${key.reportName}.json"))

                failOnIssues = spec.failOnIssues

                roots = spec.application.rootSelectorSpec.type

                projectName.set(project.name)
            }

            project.configureAndroidOutputs(task, selector, { spec.provided.dependencies }) { spec.application.androidSpec }
        }
    }

    @JvmInline
    private value class CheckKey(val check: String) {
        val taskName: String get() = "expediter" + check.replaceFirstChar(Char::titlecase)
        val reportName: String get() = if (check == "default") {
            "expediter"
        } else {
            "expediter-$check"
        }
    }
}

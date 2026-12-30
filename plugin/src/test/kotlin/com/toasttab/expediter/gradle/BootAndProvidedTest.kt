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

import com.toasttab.expediter.gradle.config.ExpediterCheckSpec
import com.toasttab.expediter.gradle.config.ExpediterExtension
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.newInstance
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectCatching
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.hasSize
import strikt.assertions.isA
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isFailure
import strikt.assertions.isFalse
import strikt.assertions.isNull
import strikt.assertions.isTrue

class BootAndProvidedTest {
    private fun project() = ProjectBuilder.builder().build().also {
        it.pluginManager.apply("java")
        it.pluginManager.apply(ExpediterPlugin::class.java)
    }

    private val Project.expediter get() = extensions.getByType<ExpediterExtension>()

    private fun Project.expediterTask(check: String = "default") =
        tasks.named<ExpediterTask>("expediter" + check.replaceFirstChar(Char::titlecase)).get()

    @Test
    fun `hidden android classes are optional up to api 27`() {
        val project = project()

        project.expediter.boot {
            android {
                sdk = 27
            }
        }

        val task = project.expediterTask()

        expectThat(task.typeDescriptors.from).hasSize(1)
        expectThat(task.hiddenTypeDescriptors.from).hasSize(1)
        expectThat(task.providedTypeDescriptors.from).isEmpty()
        expectThat(task.expectedHiddenTypeDescriptors.get()).isEqualTo("com.toasttab.android:gummy-bears-api-27:${BuildConfig.GUMMY_BEARS_VERSION}:hidden@expediter")
    }

    @Test
    fun `hidden android classes become boot classes when the application uses the library`() {
        val project = project()

        project.expediter.boot {
            android {
                sdk = 27
                usesLibrary("org.apache.http.legacy")
            }
        }

        val task = project.expediterTask()

        expectThat(task.typeDescriptors.from).hasSize(2)
        expectThat(task.hiddenTypeDescriptors.from).isEmpty()
        expectThat(task.providedTypeDescriptors.from).isEmpty()
        expectThat(task.expectedHiddenTypeDescriptors.isPresent).isFalse()
    }

    @Test
    fun `android libraries are provided from api 28`() {
        val project = project()

        project.expediter.boot {
            android {
                sdk = 28
                usesLibrary("org.apache.http.legacy")
            }
        }

        val task = project.expediterTask()

        expectThat(task.typeDescriptors.from).hasSize(1)
        expectThat(task.hiddenTypeDescriptors.from).isEmpty()
        expectThat(task.providedTypeDescriptors.from).hasSize(1)
        expectThat(task.expectedHiddenTypeDescriptors.isPresent).isFalse()
    }

    @Test
    fun `there are no hidden android classes from api 28`() {
        val project = project()

        project.expediter.boot {
            android {
                sdk = 28
            }
        }

        val task = project.expediterTask()

        expectThat(task.hiddenTypeDescriptors.from).isEmpty()
        expectThat(task.providedTypeDescriptors.from).isEmpty()
    }

    @Test
    fun `jvm and android boot classpaths are mutually exclusive`() {
        val project = project()

        project.expediter.boot {
            jvmVersion = 11

            android {
                sdk = 21
            }
        }

        expectCatching { project.expediterTask() }.isFailure()
    }

    @Test
    fun `provided dependencies cannot be combined with application configurations`() {
        val project = project()

        project.expediter.application {
            configuration("runtimeClasspath")
        }

        project.expediter.provided {
            dependencies()
        }

        expectCatching { project.expediterTask() }.isFailure()
    }

    @Test
    fun `provided dependencies replace the dependencies of the default application`() {
        val project = project()

        project.expediter.provided {
            dependencies()
        }

        val task = project.expediterTask()

        expectThat(task.applicationArtifacts.from).isEmpty()
        expectThat(task.providedArtifacts.from).hasSize(1)
        expectThat(task.sourceSetOutputs.from).hasSize(1)
    }

    @Test
    fun `dependencies are application classes by default`() {
        val project = project()
        project.expediter.failOnIssues = true

        val task = project.expediterTask()

        expectThat(task.applicationArtifacts.from).hasSize(1)
        expectThat(task.providedArtifacts.from).isEmpty()
    }

    @Test
    fun `boot and provided classes of a named check`() {
        val project = project()

        listOf("boot", "provided", "descriptors", "signatures").forEach { project.configurations.create(it) }

        project.expediter.check("named") {
            boot {
                configuration("boot")
                expediterConfiguration("descriptors")
                animalSnifferConfiguration("signatures")
            }

            provided {
                configuration("provided")
                expediterConfiguration("descriptors")
                animalSnifferConfiguration("signatures")
            }
        }

        val task = project.expediterTask("named")

        expectThat(task.bootArtifacts.from).hasSize(1)
        expectThat(task.typeDescriptors.from).hasSize(1)
        expectThat(task.animalSnifferSignatures.from).hasSize(1)
        expectThat(task.providedArtifacts.from).hasSize(1)
        expectThat(task.providedTypeDescriptors.from).hasSize(1)
        expectThat(task.providedAnimalSnifferSignatures.from).hasSize(1)
    }

    @Test
    fun `provided classes do not replace the default boot classpath`() {
        val project = project()

        project.configurations.create("provided")

        project.expediter.provided {
            configuration("provided")
        }

        expectThat(project.expediterTask().defaultBoot).isTrue()
    }

    @Suppress("DEPRECATION")
    @Test
    fun `legacy platform configures the boot classpath`() {
        val spec = project().objects.newInstance<ExpediterCheckSpec>()

        spec.platform {
            jvmVersion = 11
            expediterConfiguration("descriptors")
            animalSnifferConfiguration("signatures")

            android {
                gummyBearsVersion = "0.16.0"
            }
        }

        expectThat(spec.boot) {
            get { jvmVersion }.isEqualTo(11)
            get { expediterConfigurations }.containsExactly("descriptors")
            get { animalSnifferConfigurations }.containsExactly("signatures")
            get { androidSpec.gummyBearsVersion }.isEqualTo("0.16.0")
        }

        expectThat(spec.platform) {
            get { jvmVersion }.isEqualTo(11)
            get { expediterConfigurations }.containsExactly("descriptors")
            get { animalSnifferConfigurations }.containsExactly("signatures")
            get { androidSpec }.isEqualTo(spec.boot.androidSpec)
            get { configurations }.isEmpty()
        }

        expectThat(spec.provided.configurations).isEmpty()
    }

    @Suppress("DEPRECATION")
    @Test
    fun `legacy platform of jars is provided and replaces the default boot classpath`() {
        val project = project()

        project.configurations.create("jars")

        project.expediter.platform {
            configuration("jars")
        }

        val task = project.expediterTask()

        expectThat(task.providedArtifacts.from).hasSize(1)
        expectThat(task.bootArtifacts.from).isEmpty()
        expectThat(task.defaultBoot).isFalse()
        expectThat(task.defaultJvmVersion).isNull()
    }

    @Test
    fun `unsupported android libraries are rejected`() {
        val project = project()

        expectCatching {
            project.expediter.boot {
                android {
                    usesLibrary("android.test.runner")
                }
            }
        }.isFailure().isA<GradleException>()
    }
}

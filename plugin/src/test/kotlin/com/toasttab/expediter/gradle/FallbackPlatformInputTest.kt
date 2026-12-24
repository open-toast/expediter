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

import com.toasttab.expediter.gradle.config.ExpediterExtension
import org.gradle.api.Action
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

class FallbackPlatformInputTest {
    private fun task(configure: Action<ExpediterExtension>): ExpediterTask {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.pluginManager.apply(ExpediterPlugin::class.java)

        configure.execute(project.extensions.getByType<ExpediterExtension>())

        return project.tasks.named<ExpediterTask>("expediterDefault").get()
    }

    @Test
    fun `current JVM is an input when it is used as the platform`() {
        val task = task {
            failOnIssues = true
        }

        expectThat(task.fallbackPlatformJvmVersion).isEqualTo(Runtime.version().feature())
    }

    @Test
    fun `current JVM is not an input when a platform is configured`() {
        val task = task {
            platform {
                jvmVersion = 11
            }
        }

        expectThat(task.fallbackPlatformJvmVersion).isNull()
    }

    @Test
    fun `current JVM is not an input when the platform is described by files`() {
        val platforms = listOf<ExpediterExtension.(String) -> Unit>(
            { conf -> platform { animalSnifferConfiguration(conf) } },
            { conf -> platform { expediterConfiguration(conf) } },
            { conf -> platform { configuration(conf) } }
        )

        for (platform in platforms) {
            val project = ProjectBuilder.builder().build()
            project.pluginManager.apply("java")
            project.pluginManager.apply(ExpediterPlugin::class.java)

            project.configurations.create("platformFiles")
            project.dependencies.add("platformFiles", project.files(project.file("platform.jar").apply { writeText("") }))

            project.extensions.getByType<ExpediterExtension>().platform("platformFiles")

            expectThat(project.tasks.named<ExpediterTask>("expediterDefault").get().fallbackPlatformJvmVersion).isNull()
        }
    }
}

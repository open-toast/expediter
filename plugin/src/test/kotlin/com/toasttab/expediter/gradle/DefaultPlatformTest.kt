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
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

class DefaultPlatformTest {
    private fun project(plugin: String = "java") = ProjectBuilder.builder().build().also {
        it.pluginManager.apply(plugin)
        it.pluginManager.apply(ExpediterPlugin::class.java)
    }

    private val Project.expediter get() = extensions.getByType<ExpediterExtension>()
    private val Project.java get() = extensions.getByType<JavaPluginExtension>()

    private fun Project.defaultJvmVersion(task: String = "expediterDefault") = tasks.named<ExpediterTask>(task).get().defaultJvmVersion

    @Test
    fun `default platform is the target compatibility of the java extension`() {
        val project = project()
        project.expediter.failOnIssues = true

        // configured after the check is declared
        project.java.targetCompatibility = JavaVersion.VERSION_11

        expectThat(project.defaultJvmVersion()).isEqualTo(11)
    }

    @Test
    fun `default platform follows the toolchain`() {
        val project = project()
        project.expediter.failOnIssues = true
        project.java.toolchain.languageVersion.set(JavaLanguageVersion.of(9))

        expectThat(project.defaultJvmVersion()).isEqualTo(9)
    }

    @Test
    fun `default platform prefers the release flag of the java compiler`() {
        val project = project()
        project.expediter.failOnIssues = true
        project.java.targetCompatibility = JavaVersion.VERSION_11
        project.tasks.named<JavaCompile>("compileJava").configure { options.release.set(8) }

        expectThat(project.defaultJvmVersion()).isEqualTo(8)
    }

    @Test
    fun `there is no default platform when a platform is configured`() {
        val project = project()
        project.expediter.platform { jvmVersion = 8 }

        expectThat(project.defaultJvmVersion()).isNull()
    }

    @Test
    fun `default platform is the current JVM without the java extension`() {
        val project = project("base")

        project.expediter.check("files") {
            application { file("app.jar") }
        }

        expectThat(project.defaultJvmVersion("expediterFiles")).isEqualTo(Runtime.version().feature())
    }
}

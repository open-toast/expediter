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
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.isEmpty

class DefaultCheckRegistrationTest {
    private fun checksOfUnconfiguredProject(plugin: String): Set<String> {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply(plugin)
        project.pluginManager.apply(ExpediterPlugin::class.java)

        project.extensions.getByType<ExpediterExtension>().registerDefaultCheckIfUnconfigured()

        return project.tasks.withType<ExpediterTask>().names
    }

    @Test
    fun `default check is registered for the main source set`() {
        expectThat(checksOfUnconfiguredProject("java")).containsExactly("expediterDefault")
    }

    @Test
    fun `default check is not registered without source sets`() {
        expectThat(checksOfUnconfiguredProject("base")).isEmpty()
    }

    @Test
    fun `default check is not registered without the main source set`() {
        expectThat(checksOfUnconfiguredProject("java-base")).isEmpty()
    }
}

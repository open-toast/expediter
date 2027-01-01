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
import org.gradle.kotlin.dsl.named
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class ExpediterExtensionTest {
    private val project = ProjectBuilder.builder().build().also {
        it.pluginManager.apply("java")
        it.pluginManager.apply(ExpediterPlugin::class.java)
    }

    private val extension = project.extensions.getByType<ExpediterExtension>()

    @Test
    fun `failOnIssues is false by default`() {
        expectThat(extension.failOnIssues).isFalse()
    }

    @Test
    fun `failOnIssues reflects the configured value`() {
        extension.failOnIssues = true

        expectThat(extension.failOnIssues).isTrue()
        expectThat(project.tasks.named<ExpediterTask>("expediterDefault").get().failOnIssues).isTrue()
    }
}

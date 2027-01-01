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
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThrows
import strikt.assertions.any
import strikt.assertions.contains
import strikt.assertions.isNotNull

class MissingSourceSetsTest {
    @Test
    fun `default application classes in a project without source sets fail with a helpful message`() {
        val project = ProjectBuilder.builder().build()
        // stands in for a project, such as an Android one, that has a check task but no JVM source sets
        project.pluginManager.apply("base")
        project.pluginManager.apply(ExpediterPlugin::class.java)

        project.extensions.getByType<ExpediterExtension>().platform {
            jvmVersion = 11
        }

        expectThrows<Exception> {
            project.tasks.getByName("expediterDefault")
        }.and {
            get { generateSequence<Throwable>(this) { it.cause }.map { it.message }.toList() }.any {
                isNotNull().contains("has no JVM source sets").contains("android { variant(")
            }
        }
    }
}

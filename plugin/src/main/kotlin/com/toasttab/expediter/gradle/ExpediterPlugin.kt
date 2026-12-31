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
import com.toasttab.expediter.gradle.service.ApplicationTypeCache
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.registerIfAbsent
import org.gradle.kotlin.dsl.withType
import org.gradle.language.base.plugins.LifecycleBasePlugin
import java.io.File

class ExpediterPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val cache = project.gradle.sharedServices.registerIfAbsent("expediterTypeCache", ApplicationTypeCache::class.java) {
            // the cache is shared by all the projects of a build, so its parallelism is a property of the build
            parameters.parallelism.set(
                project.providers.gradleProperty(PARALLELISM_PROPERTY).map(String::toInt)
                    .orElse(project.gradle.startParameter.maxWorkerCount)
            )

            if (project.providers.gradleProperty(CACHE_PROPERTY).map(String::toBoolean).getOrElse(true)) {
                parameters.cacheDir.set(
                    project.providers.gradleProperty(CACHE_DIR_PROPERTY).map(::File)
                        .getOrElse(File(project.gradle.gradleUserHomeDir, "caches/expediter"))
                )
            }
        }
        project.extensions.create<ExpediterExtension>("expediter", cache)

        project.tasks.register("expedite") {
            dependsOn(project.tasks.withType<ExpediterTask>())
        }

        // The check task is created by the lifecycle-base plugin, which is applied by the java,
        // kotlin, and android plugins. Those may be applied after this plugin.
        project.plugins.withType<LifecycleBasePlugin> {
            project.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) {
                dependsOn("expedite")
            }
        }
    }

    companion object {
        /**
         * The Gradle property that sets the number of threads that parse class files.
         * It defaults to the maximum number of Gradle workers.
         */
        const val PARALLELISM_PROPERTY = "expediter.parallelism"

        /**
         * The Gradle property that turns off the cache of parsed dependencies when set to `false`.
         */
        const val CACHE_PROPERTY = "expediter.cache"

        /**
         * The Gradle property that sets the directory of the cache of parsed dependencies.
         * It defaults to `caches/expediter` in the Gradle user home.
         */
        const val CACHE_DIR_PROPERTY = "expediter.cache.dir"
    }
}

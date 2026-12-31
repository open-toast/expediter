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

import org.gradle.api.Action
import org.gradle.api.model.ObjectFactory
import org.gradle.kotlin.dsl.newInstance
import javax.inject.Inject

/**
 * Describes the APIs of the runtime itself, i.e. the JVM or the Android framework. At runtime, these are
 * the classes on the boot classpath: they take precedence over all other classes of the same name.
 */
open class BootSpec @Inject constructor(
    objectFactory: ObjectFactory
) {
    val animalSnifferConfigurations: MutableList<String> = mutableListOf()
    val expediterConfigurations: MutableList<String> = mutableListOf()
    val configurations: MutableList<String> = mutableListOf()

    var jvmVersion: Int? = null

    val androidSpec: AndroidSpec = objectFactory.newInstance()

    fun android(configure: Action<AndroidSpec>) {
        configure.execute(androidSpec)
    }

    fun animalSnifferConfiguration(configuration: String) {
        animalSnifferConfigurations.add(configuration)
    }

    fun expediterConfiguration(configuration: String) {
        expediterConfigurations.add(configuration)
    }

    /**
     * Uses the jars of a configuration, e.g. one that resolves to `android.jar`, as the boot classpath.
     */
    fun configuration(configuration: String) {
        configurations.add(configuration)
    }
}

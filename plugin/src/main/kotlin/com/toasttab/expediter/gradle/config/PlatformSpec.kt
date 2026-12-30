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
import javax.inject.Inject

/**
 * The predecessor of [BootSpec] and [ProvidedSpec], which did not tell the boot classpath from provided libraries.
 * Everything but [configuration] configures the boot classpath.
 */
open class PlatformSpec @Inject constructor(
    private val boot: BootSpec
) {
    val animalSnifferConfigurations: MutableList<String> get() = boot.animalSnifferConfigurations
    val expediterConfigurations: MutableList<String> get() = boot.expediterConfigurations

    /**
     * Configurations, the jars of which are treated as provided.
     */
    val configurations: MutableList<String> = mutableListOf()

    var jvmVersion: Int?
        get() = boot.jvmVersion
        set(value) {
            boot.jvmVersion = value
        }

    val androidSpec: AndroidSpec get() = boot.androidSpec

    fun android(configure: Action<AndroidSpec>) {
        boot.android(configure)
    }

    fun animalSnifferConfiguration(configuration: String) {
        boot.animalSnifferConfiguration(configuration)
    }

    fun expediterConfiguration(configuration: String) {
        boot.expediterConfiguration(configuration)
    }

    fun configuration(configuration: String) {
        configurations.add(configuration)
    }
}

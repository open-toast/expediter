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
import org.gradle.api.logging.Logging
import org.gradle.api.model.ObjectFactory
import org.gradle.kotlin.dsl.newInstance
import javax.inject.Inject

private val LOGGER = Logging.getLogger("com.toasttab.expediter")

open class ExpediterCheckSpec @Inject constructor(
    objectFactory: ObjectFactory
) {
    val application: ApplicationSpec = objectFactory.newInstance()
    val boot: BootSpec = objectFactory.newInstance()
    val provided: ProvidedSpec = objectFactory.newInstance()

    @Deprecated(PLATFORM_DEPRECATION)
    val platform: PlatformSpec = objectFactory.newInstance(boot)

    private var platformDeprecationLogged = false
    val ignoreSpec: IgnoreSpec = objectFactory.newInstance()

    var failOnIssues: Boolean = false

    fun application(configure: Action<ApplicationSpec>) {
        configure.execute(application)
    }

    fun boot(configure: Action<BootSpec>) {
        configure.execute(boot)
    }

    fun provided(configure: Action<ProvidedSpec>) {
        configure.execute(provided)
    }

    @Deprecated(PLATFORM_DEPRECATION)
    @Suppress("DEPRECATION")
    fun platform(configure: Action<PlatformSpec>) {
        if (!platformDeprecationLogged) {
            platformDeprecationLogged = true
            LOGGER.warn("Expediter: {}", PLATFORM_DEPRECATION)
        }

        configure.execute(platform)
    }

    fun ignore(configure: Action<IgnoreSpec>) {
        configure.execute(ignoreSpec)
    }

    companion object {
        const val PLATFORM_DEPRECATION =
            "platform { } is deprecated. Use boot { } for the APIs of the JVM or Android and provided { } for dependencies that are not checked."
    }
}

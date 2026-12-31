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

import com.toasttab.expediter.gradle.BuildConfig
import org.gradle.api.GradleException

open class AndroidSpec {
    var sdk: Int? = null
    var gummyBearsVersion: String = BuildConfig.GUMMY_BEARS_VERSION

    /**
     * The flavor of core library desugaring to check against, or `null` if the application
     * is built without core library desugaring.
     */
    var coreLibraryDesugaring: CoreLibraryDesugaring? = null

    /**
     * Whether the code that declares to require a later API level than [sdk] with `@RequiresApi` is checked against
     * that API level. Otherwise, all code is checked against [sdk].
     *
     * This relies on the descriptors of all API levels, which Gummy Bears publishes as a single artifact.
     */
    var requiresApi: Boolean = false

    /**
     * The shared libraries that the application requests with `<uses-library>` in its manifest.
     */
    val libraries: MutableSet<String> = linkedSetOf()

    /**
     * Declares that the application requests a shared library with `<uses-library>` in its manifest,
     * so that the classes of the library are available to it. Only `org.apache.http.legacy` is supported.
     */
    fun usesLibrary(name: String) {
        if (name !in LIBRARY_CLASSIFIERS) {
            throw GradleException("Unsupported Android library $name. Supported libraries are ${LIBRARY_CLASSIFIERS.keys}.")
        }

        libraries.add(name)
    }

    private fun base() = if (requiresApi) {
        "com.toasttab.android:gummy-bears-api:$gummyBearsVersion"
    } else {
        "com.toasttab.android:gummy-bears-api-$sdk:$gummyBearsVersion"
    }

    fun artifact(): String {
        return when (val flavor = coreLibraryDesugaring) {
            null -> "${base()}@expediter"
            else -> "${base()}:${flavor.classifier}@expediter"
        }
    }

    /**
     * The descriptors of the classes that are on the boot classpath of this [sdk] but are not its APIs,
     * or `null` if there are none. Up to API 27, these are the built-in copies of commons-codec, commons-logging,
     * and, from API 23, the Apache HTTP client.
     */
    fun hiddenArtifact(): String? {
        // the versioned descriptors cover every API level, including the ones where nothing is hidden
        return if (requiresApi || requireNotNull(sdk) < SHARED_LIBRARIES_MIN_SDK) "${base()}:hidden@expediter" else null
    }

    /**
     * The descriptors of the shared [libraries] that are not on the boot classpath of this [sdk].
     */
    fun libraryArtifacts(): List<String> {
        return if (!requiresApi && requireNotNull(sdk) < SHARED_LIBRARIES_MIN_SDK) {
            emptyList()
        } else {
            libraries.map { "${base()}:${LIBRARY_CLASSIFIERS.getValue(it)}@expediter" }
        }
    }

    companion object {
        /**
         * The first API level where `org.apache.http.legacy` is a shared library and not a part of the boot classpath.
         */
        const val SHARED_LIBRARIES_MIN_SDK = 28

        private val LIBRARY_CLASSIFIERS = mapOf("org.apache.http.legacy" to "httpLegacy")
    }
}

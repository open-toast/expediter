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
package com.toasttab.expediter.provider

/**
 * The layers of a platform at each of its versions.
 *
 * Application code is checked against [baseVersion], which is the earliest version that the application runs on,
 * e.g. the `minSdk` of an Android application. Code that declares that it requires a later version,
 * e.g. with `@RequiresApi`, is checked against that version instead.
 *
 * @param versions the versions that [layers] can be requested for
 */
class VersionedPlatformTypeLayers(
    val baseVersion: Int,
    versions: Collection<Int>,
    private val layers: (Int) -> PlatformTypeLayers
) {
    private val versions = versions.sorted()

    init {
        require(baseVersion in versions) { "Version $baseVersion is not one of the described versions ${this.versions}" }
    }

    /**
     * @return the version to check the code that requires at least [requiredVersion] against, which is the earliest
     * described version that the code can run on. If the code requires a version later than the latest
     * described one, it is checked against the latest one.
     */
    fun versionFor(requiredVersion: Int): Int {
        return if (requiredVersion <= baseVersion) {
            baseVersion
        } else {
            versions.firstOrNull { it >= requiredVersion } ?: versions.last()
        }
    }

    fun forVersion(version: Int): PlatformTypeLayers = layers(version)

    companion object {
        /**
         * A platform that is only described in one version.
         */
        fun unversioned(layers: PlatformTypeLayers) = VersionedPlatformTypeLayers(0, listOf(0)) { layers }
    }
}

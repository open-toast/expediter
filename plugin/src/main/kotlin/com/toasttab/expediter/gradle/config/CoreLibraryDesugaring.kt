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

/**
 * The flavor of `desugar_jdk_libs` 2.x that the application is built with.
 *
 * Each flavor maps to the classifier of the matching Gummy Bears type descriptors.
 */
enum class CoreLibraryDesugaring(internal val classifier: String) {
    /** `com.android.tools:desugar_jdk_libs_minimal` */
    MINIMAL("coreLib2Minimal"),

    /** `com.android.tools:desugar_jdk_libs` */
    DEFAULT("coreLib2"),

    /** `com.android.tools:desugar_jdk_libs_nio` */
    NIO("coreLib2Nio")
}

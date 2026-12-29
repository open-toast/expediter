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

package com.toasttab.expediter.types

import java.io.File

/**
 * Reference to a class file with additional metadata describing where the class file comes from.
 */
data class ClassfileSource(
    val file: File,
    val type: ClassfileSourceType,
    /** the name by which this source is reported, the file name by default */
    val name: String = file.name
) {
    /**
     * Names this source by its path relative to the root directory, e.g. `app/build/classes/java/main`,
     * if it is located under the root directory. File names alone can be ambiguous, e.g. the class directories
     * of a project are typically all called `main`.
     */
    fun namedRelativeTo(root: File): ClassfileSource {
        val absoluteRoot = root.absoluteFile.normalize()
        val absoluteFile = file.absoluteFile.normalize()

        return if (absoluteFile != absoluteRoot && absoluteFile.startsWith(absoluteRoot)) {
            copy(name = absoluteFile.relativeTo(absoluteRoot).invariantSeparatorsPath)
        } else {
            this
        }
    }
}

enum class ClassfileSourceType {
    /** unmanaged by the build system, e.g. a raw jar file */
    UNKNOWN,

    /** compiled from source in the current project/subproject */
    PROJECT,

    /** a different subproject within the same project */
    SUBPROJECT_DEPENDENCY,

    /** an external dependency managed by the build system */
    EXTERNAL_DEPENDENCY
}

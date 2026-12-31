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
 * The types that are available to the application at runtime but are not a part of it. They are not inspected.
 *
 * A type is resolved by name the way the runtime does, in the order of class loader delegation:
 * first against [boot], then against [provided], and only then against the types of the application.
 *
 * @param boot the types of the runtime itself, i.e. the JVM or the Android framework
 * @param hidden the types that are on the boot classpath but are not its APIs, such as the copy of commons-codec
 * that is built into older versions of Android. A hidden type takes precedence over a provided or an application type
 * of the same name, like any [boot] type does, but it does not satisfy a reference on its own.
 * @param provided the types of the libraries that the runtime environment supplies in addition to [boot]
 */
class PlatformTypeLayers(
    val boot: PlatformTypeProvider,
    val hidden: PlatformTypeProvider = NONE,
    val provided: PlatformTypeProvider = NONE
) {
    private companion object {
        val NONE = PlatformTypeProviderChain(emptyList())
    }
}

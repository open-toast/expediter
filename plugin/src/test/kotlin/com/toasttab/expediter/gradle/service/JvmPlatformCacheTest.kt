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

package com.toasttab.expediter.gradle.service

import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isNotNull
import strikt.assertions.isNotSameInstanceAs
import strikt.assertions.isSameInstanceAs

class JvmPlatformCacheTest {
    private val cache = ProjectBuilder.builder().build().gradle.sharedServices
        .registerIfAbsent("cache", ApplicationTypeCache::class.java) { }
        .get()

    @Test
    fun `jvm platform providers are shared per version and closed with the service`() {
        val java8 = cache.jvmPlatform(8)

        expectThat(cache.jvmPlatform(8)).isSameInstanceAs(java8)
        expectThat(cache.jvmPlatform(11)).isNotSameInstanceAs(java8)
        expectThat(java8.lookupPlatformType("java/lang/Object")).isNotNull()

        cache.close()

        expectThrows<IllegalStateException> {
            java8.lookupPlatformType("java/lang/Object")
        }
    }

    @Test
    fun `platform of the current jvm holds no resources to close`() {
        // when the target matches the current JVM, its platform is read via the JVM itself and not from ct.sym
        val current = cache.jvmPlatform(Runtime.version().feature())

        cache.close()

        expectThat(cache.jvmPlatform(Runtime.version().feature())).isSameInstanceAs(current)
    }
}

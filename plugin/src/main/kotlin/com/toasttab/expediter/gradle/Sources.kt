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

import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.capabilities.Capability
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.internal.artifacts.configurations.ArtifactCollectionInternal
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ArtifactVisitor
import org.gradle.api.internal.artifacts.ivyservice.resolveengine.artifact.ResolvableArtifact
import org.gradle.api.internal.attributes.ImmutableAttributes
import org.gradle.api.logging.Logging
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Provider
import org.gradle.internal.DisplayName
import org.gradle.internal.component.external.model.ImmutableCapabilities
import org.gradle.internal.component.model.VariantIdentifier

private val LOGGER = Logging.getLogger("com.toasttab.expediter")

// Files that are explicitly listed as application classes are treated like the classes of the project itself,
// i.e. they are roots. Otherwise, a check that only consists of such files would have no roots and inspect nothing.
fun ConfigurableFileCollection.sources() = map { ClassfileSource(it, ClassfileSourceType.PROJECT) }

fun ResolvableArtifact.source() = when (id.componentIdentifier) {
    is ModuleComponentIdentifier -> ClassfileSource(file, ClassfileSourceType.EXTERNAL_DEPENDENCY)
    is ProjectComponentIdentifier -> ClassfileSource(file, ClassfileSourceType.SUBPROJECT_DEPENDENCY)
    else -> ClassfileSource(file, ClassfileSourceType.UNKNOWN)
}

// Note that ArtifactCollection.artifactFiles coalesces multiple files associated
// with the same artifact; for example, when a project dependency has multiple outputs
// (e.g. build/classes/kotlin/main and build/classes/java/main), only one of those
// outputs will be present in ArtifactCollection.artifactFiles.
//
// To deal with that, we visit all artifacts, similarly to the implementation
// of ArtifactCollection.artifactFiles, but we don't coalesce the files.
//
// The ArtifactVisitor#visitArtifact API is internal and differs across Gradle versions,
// so we have to "override" multiple versions of this method.
class ArtifactCollectingVisitor : ArtifactVisitor {
    private val sources = mutableListOf<ClassfileSource>()
    private val failures = mutableListOf<Throwable>()

    // Gradle >= 9
    override fun visitArtifact(
        artifactSetName: DisplayName,
        sourceVariantId: VariantIdentifier,
        attributes: ImmutableAttributes,
        capabilities: ImmutableCapabilities,
        artifact: ResolvableArtifact
    ) {
        sources.add(artifact.source())
    }

    // Gradle >= 8.14 < 9
    @Suppress("unused", "unused_parameter")
    fun visitArtifact(
        variantName: DisplayName,
        variantAttributes: ImmutableAttributes,
        capabilities: ImmutableCapabilities,
        artifact: ResolvableArtifact
    ) {
        sources.add(artifact.source())
    }

    // Gradle >= 8.6 < 8.14
    @Suppress("unused", "unused_parameter")
    fun visitArtifact(
        variantName: DisplayName,
        variantAttributes: AttributeContainer,
        capabilities: ImmutableCapabilities,
        artifact: ResolvableArtifact
    ) {
        sources.add(artifact.source())
    }

    // Gradle < 8.6
    @Suppress("unused", "unused_parameter")
    fun visitArtifact(
        variantName: DisplayName,
        variantAttributes: AttributeContainer,
        capabilities: List<Capability>,
        artifact: ResolvableArtifact
    ) {
        sources.add(artifact.source())
    }

    override fun requireArtifactFiles() = true

    override fun visitFailure(failure: Throwable) {
        failures.add(failure)
    }

    fun sources() = sources

    fun failures() = failures
}

// Returns a provider that, when realized, visits all artifacts of the given
// collection (without coalescing — see note above) and classifies them by
// component identifier. The resulting List<ClassfileSource> is serializable
// and safe to hold as task state under the configuration cache.
fun ArtifactCollection.toClassfileSources(): Provider<List<ClassfileSource>> =
    artifactFiles.elements.map {
        val visitor = ArtifactCollectingVisitor()
        (this as ArtifactCollectionInternal).visitArtifacts(visitor)

        // Artifact views are lenient, so that artifacts of other types are skipped. As a side effect,
        // dependencies that fail to resolve are skipped as well. Their classes would then be silently
        // absent from the inspected classpath, so at least make the failures visible.
        for (failure in visitor.failures()) {
            LOGGER.warn("Expediter could not resolve some of the classes to inspect, the report may be inaccurate: {}", failure.message)
        }

        visitor.sources().toList()
    }

fun ListProperty<out FileSystemLocation>.sources() = get().map { ClassfileSource(it.asFile, ClassfileSourceType.PROJECT) }

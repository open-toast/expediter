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

class TypeHierarchy(
    val type: Type,
    val superTypes: Set<OptionalType>
) {
    // hierarchies are resolved for every member access, so the result is computed once
    private val resolved: ResolvedTypeHierarchy by lazy {
        val missing = missingSuperTypes()
        val circular = circularSuperTypes()
        if (missing.isNotEmpty() || circular.isNotEmpty()) {
            ResolvedTypeHierarchy.IncompleteTypeHierarchy(type, missing.toSet(), circular.toSet())
        } else {
            ResolvedTypeHierarchy.CompleteTypeHierarchy(
                type,
                presentSuperTypes()
            )
        }
    }

    fun resolve(): ResolvedTypeHierarchy = resolved

    fun missingSuperTypes() = superTypes.filterIsInstance<OptionalType.MissingType>()

    fun circularSuperTypes() = superTypes.filterIsInstance<OptionalType.CircularType>()

    fun presentSuperTypes() = superTypes.filterIsInstance<OptionalType.PresentType>().map { it.type }
}

/**
 * Sum type of [TypeDescriptor | MissingType = type not found on app's classpath]
 */
sealed class OptionalType {
    abstract val name: String

    class PresentType(val type: Type) : OptionalType() {
        override val name: String
            get() = type.name
    }

    class MissingType(override val name: String) : OptionalType()

    /**
     * A supertype that is its own (indirect) supertype, e.g. when `A extends B` and `B extends A`
     * come from mismatched versions of a library. Such types cannot be loaded at runtime.
     */
    class CircularType(override val name: String) : OptionalType()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as OptionalType

        return name == other.name
    }

    override fun hashCode() = name.hashCode()
}

sealed interface OptionalResolvedTypeHierarchy {
    class NoType(val name: String) : OptionalResolvedTypeHierarchy
}

sealed interface ResolvedTypeHierarchy : OptionalResolvedTypeHierarchy, IdentifiesType {
    val type: Type

    override val name get() = type.name

    class IncompleteTypeHierarchy(
        override val type: Type,
        val missingType: Set<OptionalType.MissingType>,
        val circularType: Set<OptionalType.CircularType> = emptySet()
    ) : ResolvedTypeHierarchy
    class CompleteTypeHierarchy(override val type: Type, val superTypes: Iterable<Type>) : ResolvedTypeHierarchy {
        val allTypes: Sequence<Type> get() = sequenceOf(type) + superTypes
    }
}

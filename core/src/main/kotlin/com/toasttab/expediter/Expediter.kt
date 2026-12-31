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

package com.toasttab.expediter

import com.toasttab.expediter.access.AccessCheck
import com.toasttab.expediter.ignore.Ignore
import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.parser.SignatureParser
import com.toasttab.expediter.provider.ApplicationTypesProvider
import com.toasttab.expediter.provider.PlatformTypeLayers
import com.toasttab.expediter.provider.PlatformTypeProvider
import com.toasttab.expediter.provider.VersionedPlatformTypeLayers
import com.toasttab.expediter.roots.RootSelector
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ApplicationTypeContainer
import com.toasttab.expediter.types.InspectedTypes
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import com.toasttab.expediter.types.OptionalResolvedTypeHierarchy
import com.toasttab.expediter.types.PlatformType
import com.toasttab.expediter.types.PolymorphicMethods
import com.toasttab.expediter.types.ResolvedTypeHierarchy
import com.toasttab.expediter.types.Type
import com.toasttab.expediter.types.members
import protokt.v1.toasttab.expediter.v1.AccessDeclaration
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor

class Expediter private constructor(
    private val ignore: Ignore,
    private val appTypes: ApplicationTypeContainer,
    private val platform: VersionedPlatformTypeLayers,
    private val rootSelector: RootSelector,
    // only tells this constructor from the public ones
    @Suppress("UNUSED_PARAMETER") versioned: Unit
) {
    constructor(
        ignore: Ignore,
        appTypes: ApplicationTypeContainer,
        platform: PlatformTypeLayers,
        rootSelector: RootSelector
    ) : this(ignore, appTypes, VersionedPlatformTypeLayers.unversioned(platform), rootSelector, Unit)

    /**
     * Checks the application against [VersionedPlatformTypeLayers.baseVersion] of the platform, except for the code
     * that declares to require a later version, which is checked against that version.
     */
    constructor(
        ignore: Ignore,
        appTypes: ApplicationTypeContainer,
        platform: VersionedPlatformTypeLayers,
        rootSelector: RootSelector = RootSelector.All
    ) : this(ignore, appTypes, platform, rootSelector, Unit)

    constructor(
        ignore: Ignore,
        appTypes: ApplicationTypeContainer,
        platformTypeProvider: PlatformTypeProvider,
        rootSelector: RootSelector
    ) : this(ignore, appTypes, PlatformTypeLayers(platformTypeProvider), rootSelector)

    constructor(
        ignore: Ignore,
        appTypes: ApplicationTypesProvider,
        platformTypeProvider: PlatformTypeProvider,
        rootSelector: RootSelector = RootSelector.All
    ) : this(ignore, appTypes, PlatformTypeLayers(platformTypeProvider), rootSelector)

    constructor(
        ignore: Ignore,
        appTypes: ApplicationTypesProvider,
        platform: PlatformTypeLayers,
        rootSelector: RootSelector = RootSelector.All
    ) : this(ignore, ApplicationTypeContainer.create(appTypes.types()), platform, rootSelector)

    // types as seen in each version of the platform that some code is checked against
    private val inspectedTypesByVersion = hashMapOf<Int, InspectedTypes>()

    private fun inspectedTypes(version: Int) = inspectedTypesByVersion.getOrPut(version) {
        InspectedTypes(appTypes, platform.forVersion(version))
    }

    private val inspectedTypes: InspectedTypes get() = inspectedTypes(platform.baseVersion)

    /**
     * @return the version of the platform that the type declares to require, either itself or by being
     * nested in a type or declared in a method that does, or 0 if none
     */
    private fun requiredVersion(type: ApplicationType): Int {
        var version = 0
        var current = type
        val visited = hashSetOf<String>()

        while (visited.add(current.name)) {
            val requirements = current.versionRequirements

            version = maxOf(version, requirements.type ?: 0)

            val enclosing = requirements.enclosingType?.let { appTypes.appTypes[it] } ?: break

            requirements.enclosingMethod?.let { method ->
                version = maxOf(version, enclosing.versionRequirements.members[method] ?: 0)
            }

            current = enclosing
        }

        return version
    }

    // members of each type indexed by their symbolic references, built on first use
    private val memberIndex = hashMapOf<Type, Map<MemberSymbolicReference, MemberDescriptor>>()

    private fun members(type: Type) = memberIndex.getOrPut(type) {
        val members = hashMapOf<MemberSymbolicReference, MemberDescriptor>()

        for (m in type.descriptor.members) {
            // the first declaration wins, as it would in a linear scan
            members.putIfAbsent(MemberSymbolicReference(m.requireRef.name, m.requireRef.signature), m)
        }

        members
    }

    private fun ResolvedTypeHierarchy.CompleteTypeHierarchy.resolveMember(access: MemberAccess): MemberWithDeclaringType? {
        for (cls in filterToAccessType(access)) {
            val member = members(cls)[access.ref]

            if (member != null) {
                return MemberWithDeclaringType(member, cls)
            }
        }

        return null
    }

    private fun findIssues(appType: ApplicationType): Collection<Issue> {
        val typeVersion = requiredVersion(appType)
        val inspectedTypes = inspectedTypes(platform.versionFor(typeVersion))
        val hierarchy = inspectedTypes.resolveHierarchy(appType)
        val issues = mutableListOf<Issue>()

        val missingApplicationSupertypes = hashSetOf<String>()

        when (hierarchy) {
            is ResolvedTypeHierarchy.IncompleteTypeHierarchy -> {
                hierarchy.missingType.mapTo(missingApplicationSupertypes) { it.name }

                if (missingApplicationSupertypes.isNotEmpty()) {
                    issues.add(
                        Issue.MissingApplicationSuperType(
                            appType.name,
                            missingApplicationSupertypes
                        )
                    )
                }

                if (hierarchy.circularType.isNotEmpty()) {
                    issues.add(
                        Issue.CircularApplicationSuperType(
                            appType.name,
                            hierarchy.circularType.map { it.name }.toSet()
                        )
                    )
                }
            }

            is ResolvedTypeHierarchy.CompleteTypeHierarchy -> {
                val finalSupertypes = hierarchy.superTypes.filter { it.descriptor.extensibility == TypeExtensibility.FINAL }
                    .toList()
                if (finalSupertypes.isNotEmpty()) {
                    issues.add(
                        Issue.FinalApplicationSuperType(
                            appType.name,
                            finalSupertypes.map { it.name }.toSet()
                        )
                    )
                }
            }
        }

        issues.addAll(findSupertypeKindIssues(appType, inspectedTypes))

        val scopes = appType.versionRequirements.scopes

        if (scopes.isEmpty()) {
            issues.addAll(findReferenceIssues(appType, inspectedTypes, appType.memberAccess, appType.referencedTypes))
        } else {
            for (scope in scopes) {
                // a member cannot run on a version of the platform that its type cannot run on
                val scopeVersion = maxOf(typeVersion, scope.version ?: 0)

                issues.addAll(
                    findReferenceIssues(
                        appType,
                        inspectedTypes(platform.versionFor(scopeVersion)),
                        scope.memberAccess,
                        scope.referencedTypes
                    )
                )
            }
        }

        return issues.filter {
            when (it) {
                // if application type A extends a missing type B and refers to it otherwise
                // (which is typically via the super constructor), only report the missing supertype issue
                is Issue.MissingType -> !missingApplicationSupertypes.contains(it.target)
                else -> true
            }
        }
    }

    /**
     * Checks the references that an application type makes against one version of the platform.
     */
    private fun findReferenceIssues(
        appType: ApplicationType,
        inspectedTypes: InspectedTypes,
        memberAccess: Set<MemberAccess>,
        referencedTypes: Set<String>
    ): Collection<Issue> {
        val hierarchy = inspectedTypes.resolveHierarchy(appType)
        val issues = mutableListOf<Issue>()
        val missingTypes = hashSetOf<String>()

        for (refType in referencedTypes) {
            val chain = inspectedTypes.resolveHierarchy(refType)

            if (chain is OptionalResolvedTypeHierarchy.NoType) {
                missingTypes.add(refType)
            } else if (chain is ResolvedTypeHierarchy.IncompleteTypeHierarchy && chain.type is PlatformType && chain.missingType.isNotEmpty()) {
                issues.add(Issue.MissingSuperType(appType.name, refType, chain.missingType.map { it.name }.toSet()))
            }
        }

        issues.addAll(missingTypes.map { Issue.MissingType(appType.name, it) })

        issues.addAll(
            memberAccess.mapNotNull { access ->
                findIssue(appType, hierarchy, access, inspectedTypes.resolveHierarchy(access.targetType))
            }
        )

        return issues.filter {
            when (it) {
                // if application type A refers to a type B with a missing supertype C
                // and also refers to C directly, only report the latter
                is Issue.MissingSuperType -> !missingTypes.containsAll(it.missing)
                else -> true
            }
        }
    }

    /**
     * A class file names exactly one superclass, which must be a class, and a list of superinterfaces,
     * which must be interfaces; otherwise loading the type fails with an `IncompatibleClassChangeError`.
     */
    private fun findSupertypeKindIssues(appType: ApplicationType, inspectedTypes: InspectedTypes): List<Issue> {
        val issues = mutableListOf<Issue>()

        appType.descriptor.superName?.let { superName ->
            if (inspectedTypes.flavor(superName) == TypeFlavor.INTERFACE) {
                issues.add(Issue.ApplicationSuperclassIsInterface(appType.name, superName))
            }
        }

        for (superInterface in appType.descriptor.interfaces) {
            if (inspectedTypes.flavor(superInterface) == TypeFlavor.CLASS) {
                issues.add(Issue.ApplicationSuperInterfaceIsClass(appType.name, superInterface))
            }
        }

        return issues
    }

    private fun InspectedTypes.flavor(type: String) = (resolveHierarchy(type) as? ResolvedTypeHierarchy)?.type?.descriptor?.flavor

    fun findIssues(): Set<Issue> {
        return (
            inspectedTypes.reachableTypes(rootSelector).flatMap { appType ->
                findIssues(appType)
            } + inspectedTypes.duplicateTypes
            ).filter { !ignore.ignore(it) }
            .toSet()
    }

    fun findIssue(
        type: ApplicationType,
        hierarchy: ResolvedTypeHierarchy,
        access: MemberAccess,
        chain: OptionalResolvedTypeHierarchy
    ): Issue? {
        return when (chain) {
            // if the target is an array, e.g. `[Lfoo/Bar;`, the missing type is its element type
            is OptionalResolvedTypeHierarchy.NoType -> Issue.MissingType(type.name, SignatureParser.parseInternalType(access.targetType).scalarName)

            is ResolvedTypeHierarchy.IncompleteTypeHierarchy -> {
                if (chain.type is PlatformType && chain.missingType.isNotEmpty()) {
                    Issue.MissingSuperType(
                        type.name,
                        access.targetType,
                        chain.missingType.map { it.name }.toSet()
                    )
                } else {
                    // missing supertypes of application types will be reported separately
                    null
                }
            }

            is ResolvedTypeHierarchy.CompleteTypeHierarchy -> {
                val member = chain.resolveMember(access)

                if (member == null) {
                    if (access.accessType == MethodAccessType.VIRTUAL && PolymorphicMethods.contains(access.targetType, access.ref.name)) {
                        // if invoking a polymorphic method, assume the invocation is valid
                        // because it's validated by the java compiler
                        null
                    } else {
                        Issue.MissingMember(type.name, access)
                    }
                } else {
                    val resolvedAccess = access.withDeclaringType(member.declaringType.name)

                    if (member.member.declaration == AccessDeclaration.STATIC && !access.accessType.isStatic()) {
                        Issue.AccessStaticMemberNonStatically(type.name, resolvedAccess)
                    } else if (member.member.declaration == AccessDeclaration.INSTANCE && access.accessType.isStatic()) {
                        Issue.AccessInstanceMemberStatically(type.name, resolvedAccess)
                    } else if (access.accessType == MethodAccessType.INTERFACE && chain.type.descriptor.flavor == TypeFlavor.CLASS) {
                        Issue.InterfaceCallToClass(type.name, resolvedAccess)
                    } else if (access.accessType == MethodAccessType.VIRTUAL && chain.type.descriptor.flavor == TypeFlavor.INTERFACE) {
                        Issue.VirtualCallToInterface(type.name, resolvedAccess)
                    } else if (access.isStaticOrSpecialMethodAccess() && chain.type.descriptor.flavor == TypeFlavor.CLASS && type.interfaceMethodOwners.contains(access.targetType)) {
                        // invokestatic or invokespecial via an interface method reference to what is now a class
                        Issue.InterfaceCallToClass(type.name, resolvedAccess)
                    } else if (access.isStaticOrSpecialMethodAccess() && chain.type.descriptor.flavor == TypeFlavor.INTERFACE && type.classMethodOwners.contains(access.targetType)) {
                        // invokestatic or invokespecial via a class method reference to what is now an interface
                        Issue.VirtualCallToInterface(type.name, resolvedAccess)
                    } else if (access.accessType == MethodAccessType.SPECIAL && !access.ref.isConstructor() && hierarchy is ResolvedTypeHierarchy.CompleteTypeHierarchy && !hierarchy.allTypes.contains(chain.type)) {
                        Issue.SpecialCallOutOfHierarchy(type.name, resolvedAccess)
                    } else if (!AccessCheck.allowedAccess(hierarchy, chain, member.member, member.declaringType)) {
                        Issue.AccessInaccessibleMember(type.name, resolvedAccess)
                    } else {
                        null
                    }
                }
            }
        }
    }
}
private fun MemberAccess.isStaticOrSpecialMethodAccess() = accessType == MethodAccessType.STATIC || accessType == MethodAccessType.SPECIAL

private class MemberWithDeclaringType(
    val member: MemberDescriptor,
    val declaringType: Type
)

private fun ResolvedTypeHierarchy.CompleteTypeHierarchy.filterToAccessType(access: MemberAccess): Sequence<Type> {
    return if (access is MemberAccess.MethodAccess && access.accessType == MethodAccessType.SPECIAL && access.ref.isConstructor()) {
        // when invoking constructors, invokespecial dispatches statically
        // when invoking super methods, invokespecial dispatches mostly dynamically
        sequenceOf(type)
    } else {
        // fields and methods, except for constructors can be declared on any type in the hierarchy
        allTypes
    }
}

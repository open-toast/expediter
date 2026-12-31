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

package com.toasttab.expediter.parser

import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.FieldAccessType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import protokt.v1.toasttab.expediter.v1.AccessDeclaration
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Reads and writes parsed application types in a compact binary format, which is much cheaper to read
 * than the class files are to parse. The format is private to a version of Expediter; it is meant for caches
 * that are discarded when [VERSION] changes.
 *
 * Every distinct string is written once, in a table that precedes the types, and is a single instance when read back.
 */
object ApplicationTypeCodec {
    /**
     * Changes whenever the format or what the parser extracts from a class file changes.
     */
    const val VERSION = 1

    private const val MAGIC = 0x45585054 // EXPT

    private val protections = listOf(
        AccessProtection.UNKNOWN,
        AccessProtection.PRIVATE,
        AccessProtection.PROTECTED,
        AccessProtection.PACKAGE_PRIVATE,
        AccessProtection.PUBLIC
    )
    private val declarations = listOf(AccessDeclaration.UNKNOWN, AccessDeclaration.STATIC, AccessDeclaration.INSTANCE)
    private val flavors = listOf(TypeFlavor.UNKNOWN, TypeFlavor.CLASS, TypeFlavor.INTERFACE)
    private val extensibilities = listOf(TypeExtensibility.UNKNOWN, TypeExtensibility.FINAL, TypeExtensibility.NOT_FINAL)
    private val methodAccessTypes = MethodAccessType.values()
    private val fieldAccessTypes = FieldAccessType.values()

    private class Writer(private val out: DataOutputStream) {
        val strings = LinkedHashMap<String, Int>()

        fun int(value: Int) {
            // unsigned LEB128
            var v = value
            while (v and 0x7f.inv() != 0) {
                out.writeByte((v and 0x7f) or 0x80)
                v = v ushr 7
            }
            out.writeByte(v)
        }

        fun string(s: String) = int(strings.getOrPut(s) { strings.size })

        fun nullableString(s: String?) = int(if (s == null) 0 else strings.getOrPut(s) { strings.size } + 1)

        fun strings(all: Collection<String>) {
            int(all.size)
            all.forEach(::string)
        }

        fun members(members: List<MemberDescriptor>) {
            int(members.size)

            for (member in members) {
                string(member.requireRef.name)
                string(member.requireRef.signature)
                int(protections.indexOf(member.protection))
                int(declarations.indexOf(member.declaration))
            }
        }

        fun type(type: ApplicationType) {
            val descriptor = type.descriptor

            string(descriptor.name)
            nullableString(descriptor.superName)
            strings(descriptor.interfaces)
            int(protections.indexOf(descriptor.protection))
            int(flavors.indexOf(descriptor.flavor))
            int(extensibilities.indexOf(descriptor.extensibility))
            members(descriptor.fields)
            members(descriptor.methods)

            int(type.memberAccess.size)

            for (access in type.memberAccess) {
                // the declaring type is only known once an access is resolved
                when (access) {
                    is MemberAccess.MethodAccess -> int(access.accessType.ordinal shl 1)
                    is MemberAccess.FieldAccess -> int((access.accessType.ordinal shl 1) or 1)
                }

                string(access.targetType)
                string(access.ref.name)
                string(access.ref.signature)
            }

            strings(type.referencedTypes)
            strings(type.interfaceMethodOwners)
            strings(type.classMethodOwners)
        }
    }

    fun write(types: Collection<ApplicationType>, stream: OutputStream) {
        // the types are encoded first, because the table of strings precedes them
        val body = java.io.ByteArrayOutputStream()
        val writer = Writer(DataOutputStream(body))

        writer.int(types.size)
        types.forEach(writer::type)

        val out = DataOutputStream(stream)

        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.writeInt(writer.strings.size)
        writer.strings.keys.forEach(out::writeUTF)
        body.writeTo(out)
        out.flush()
    }

    private class Reader(private val input: DataInputStream, private val strings: Array<String>, private val source: ClassfileSource) {
        fun int(): Int {
            var result = 0
            var shift = 0

            while (true) {
                val b = input.readUnsignedByte()
                result = result or ((b and 0x7f) shl shift)

                if (b and 0x80 == 0) {
                    return result
                }

                shift += 7
            }
        }

        fun string() = strings[int()]

        fun nullableString() = int().let { if (it == 0) null else strings[it - 1] }

        fun strings(): List<String> = List(int()) { string() }

        fun members(): List<MemberDescriptor> = List(int()) {
            val name = string()
            val signature = string()
            val protection = protections[int()]
            val declaration = declarations[int()]

            MemberDescriptor {
                ref = SymbolicReference {
                    this.name = name
                    this.signature = signature
                }
                this.protection = protection
                this.declaration = declaration
            }
        }

        fun type(): ApplicationType {
            val name = string()
            val superName = nullableString()
            val interfaces = strings()
            val protection = protections[int()]
            val flavor = flavors[int()]
            val extensibility = extensibilities[int()]
            val fields = members()
            val methods = members()

            val descriptor = TypeDescriptor {
                this.name = name
                this.superName = superName
                this.interfaces = interfaces
                this.protection = protection
                this.flavor = flavor
                this.extensibility = extensibility
                this.fields = fields
                this.methods = methods
            }

            val accesses = List(int()) {
                val kind = int()
                val target = string()
                val ref = MemberSymbolicReference(string(), string())

                if (kind and 1 == 0) {
                    MemberAccess.MethodAccess(target, null, ref, methodAccessTypes[kind shr 1])
                } else {
                    MemberAccess.FieldAccess(target, null, ref, fieldAccessTypes[kind shr 1])
                }
            }

            return ApplicationType(descriptor, accesses.toHashSet(), strings().toHashSet(), source, strings().toHashSet(), strings().toHashSet())
        }
    }

    /**
     * @return the types, or null if the stream was written by a different version of the codec
     * @throws IOException if the stream is not what [write] wrote
     */
    fun read(stream: InputStream, source: ClassfileSource): List<ApplicationType>? {
        val input = DataInputStream(stream)

        if (input.readInt() != MAGIC) {
            throw IOException("not a file of parsed types")
        }

        if (input.readInt() != VERSION) {
            return null
        }

        val strings = Array(input.readInt()) { input.readUTF() }
        val reader = Reader(input, strings, source)

        return List(reader.int()) { reader.type() }
    }
}

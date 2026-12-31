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

package com.toasttab.expediter.scanner

import com.toasttab.expediter.parser.ApplicationTypeCodec
import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Keeps the parsed types of archives on disk, so that later runs read them back instead of parsing
 * the class files again, which is an order of magnitude slower.
 *
 * An entry is keyed by the path, the size and the modification time of the archive, and by the build of Expediter
 * that wrote it, so entries are never read by a version of Expediter that parses class files differently.
 * Only archives that are not built by the project are cached; the outputs of the project change all the time.
 *
 * The cache is safe to share between processes: entries are replaced atomically, and an entry that cannot be read
 * is treated as missing.
 */
class PersistentTypeCache(private val dir: File) {
    private fun cacheable(source: ClassfileSource) = source.file.isFile &&
        source.type != ClassfileSourceType.PROJECT &&
        source.type != ClassfileSourceType.SUBPROJECT_DEPENDENCY

    private fun entry(source: ClassfileSource): File {
        val file = source.file
        val key = listOf(file.absolutePath, file.length(), file.lastModified(), ApplicationTypeCodec.VERSION, BUILD).joinToString("\n")
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

        return File(dir, hash.substring(0, 40) + SUFFIX)
    }

    /**
     * @return the types of the source that were parsed by earlier runs, or null if there are none
     */
    fun read(source: ClassfileSource): List<ApplicationType>? {
        if (!cacheable(source)) {
            return null
        }

        val entry = entry(source)

        if (!entry.isFile) {
            return null
        }

        return try {
            val types = entry.inputStream().buffered(BUFFER_SIZE).use { ApplicationTypeCodec.read(it, source) }

            // entries that are still in use are kept by the cleanup
            if (System.currentTimeMillis() - entry.lastModified() > TimeUnit.DAYS.toMillis(1)) {
                entry.setLastModified(System.currentTimeMillis())
            }

            types
        } catch (e: Exception) {
            // truncated or otherwise unreadable; it is overwritten when the source is saved
            null
        }
    }

    /**
     * Replaces the entry of the source.
     */
    fun write(source: ClassfileSource, types: Collection<ApplicationType>) {
        if (!cacheable(source)) {
            return
        }

        dir.mkdirs()

        val entry = entry(source)
        val temp = File.createTempFile(entry.name, ".tmp", dir)

        try {
            temp.outputStream().buffered(BUFFER_SIZE).use { ApplicationTypeCodec.write(types, it) }

            try {
                Files.move(temp.toPath(), entry.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), entry.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    /**
     * Deletes the entries that have not been read for the given number of days.
     */
    fun cleanup(maxAgeDays: Long = DEFAULT_MAX_AGE_DAYS) {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(maxAgeDays)

        dir.listFiles { file -> (file.name.endsWith(SUFFIX) || file.name.endsWith(".tmp")) && file.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    companion object {
        const val DEFAULT_MAX_AGE_DAYS = 30L

        private const val SUFFIX = ".types"
        private const val BUFFER_SIZE = 1 shl 16

        // identifies the build of Expediter, so that a different build does not read the entries of this one
        private val BUILD: String = try {
            val location = File(ApplicationTypeCodec::class.java.protectionDomain.codeSource.location.toURI())

            if (location.isFile) "${location.name}:${location.length()}:${location.lastModified()}" else location.path
        } catch (e: Exception) {
            "unknown"
        }
    }
}

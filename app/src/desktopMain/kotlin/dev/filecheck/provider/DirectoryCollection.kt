package dev.filecheck.provider

import dev.filecheck.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import kotlin.io.path.*

class JvmReadableFile(private val path: Path, override val size: Long) : ReadableFile {
    override suspend fun readChunks(bufferSize: Int, consume: suspend (ByteArray, Int) -> Unit) = withContext(Dispatchers.IO) { Files.newInputStream(path).buffered(bufferSize).use { input -> val buffer = ByteArray(bufferSize); while (true) { val n = input.read(buffer); if (n < 0) break; consume(buffer, n) } } }
}
class Sha256FingerprintStrategy : FingerprintStrategy {
    override suspend fun fingerprint(file: ReadableFile): FileFingerprint { val md = MessageDigest.getInstance("SHA-256"); file.readChunks { bytes, count -> md.update(bytes, 0, count) }; return FileFingerprint(file.size, Digest(DigestAlgorithm.SHA256, md.digest())) }
}
class FlowSnapshot(override val metadata: FileCollectionSnapshotMetadata, private val source: () -> Flow<FileEntry>) : FileCollectionSnapshot { override fun entries() = source() }

/** Mounted media can use this provider without changing the domain model. */
class DirectoryCollection(override val id: String, override val displayName: String, private val root: Path, private val fingerprints: FingerprintStrategy = Sha256FingerprintStrategy()) : FileCollection {
    override suspend fun scan(options: ScanOptions, onProgress: suspend (ScanProgress) -> Unit): FileCollectionSnapshot {
        require(root.isDirectory()) { "Not a directory: $root" }
        val paths = withContext(Dispatchers.IO) { Files.walk(root).use { stream -> stream.filter(Files::isRegularFile).toList() } }
        val totalBytes = paths.sumOf { runCatching { it.fileSize() }.getOrDefault(0) }; onProgress(ScanProgress(ScanStatus.METADATA, discoveredFiles = paths.size.toLong(), totalBytes = totalBytes))
        val entries = ArrayList<FileEntry>(paths.size); var bytes = 0L; var errors = 0L; val start = System.nanoTime()
        for ((index, path) in paths.withIndex()) { val relative = root.relativize(path).invariantSeparatorsPathString; val initial = runCatching { path.fileSize() }.getOrNull(); val entry = if (initial == null) errorEntry(path, relative, FileErrorKind.PERMISSION_DENIED, "Cannot read metadata") else try { val fp = fingerprints.fingerprint(JvmReadableFile(path, initial)); val finalSize = path.fileSize(); if (initial != finalSize) errorEntry(path, relative, FileErrorKind.CHANGED_DURING_SCAN, "Size changed from $initial to $finalSize", FileEntryState.CHANGED) else FileEntry(UUID.randomUUID().toString(), id, relative, path.name, initial, fp, FileEntryState.COMPLETE) } catch (e: java.nio.file.NoSuchFileException) { errorEntry(path, relative, FileErrorKind.DELETED_DURING_SCAN, e.message ?: "Deleted", FileEntryState.DELETED) } catch (e: Exception) { errorEntry(path, relative, FileErrorKind.IO, e.message ?: e.javaClass.simpleName) }
            entries += entry; if (entry.state == FileEntryState.COMPLETE) bytes += entry.size else errors++; val elapsed = (System.nanoTime()-start).coerceAtLeast(1); onProgress(ScanProgress(ScanStatus.HASHING, relative, paths.size.toLong(), (index+1).toLong(), totalBytes, bytes, bytes*1_000_000_000/elapsed, errors)) }
        val metadata = FileCollectionSnapshotMetadata(UUID.randomUUID().toString(), id, System.currentTimeMillis(), ScanStatus.COMPLETE, entries.size.toLong(), totalBytes); onProgress(ScanProgress(ScanStatus.COMPLETE, completedFiles = entries.size.toLong(), discoveredFiles = entries.size.toLong(), totalBytes = totalBytes, readBytes = bytes, errors = errors)); return FlowSnapshot(metadata) { flow { entries.forEach { emit(it) } } }
    }
    private fun errorEntry(path: Path, relative: String, kind: FileErrorKind, message: String, state: FileEntryState = FileEntryState.READ_ERROR) = FileEntry(UUID.randomUUID().toString(), id, relative, path.name, runCatching { path.fileSize() }.getOrDefault(0), null, state, FileReadError(kind, message))
}

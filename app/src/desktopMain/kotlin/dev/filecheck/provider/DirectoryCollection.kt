package dev.filecheck.provider

import dev.filecheck.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import kotlin.io.path.*

class JvmReadableFile(private val path: Path, override val size: Long) : ReadableFile {
    override suspend fun readChunks(bufferSize: Int, consume: suspend (ByteArray, Int) -> Unit) = withContext(Dispatchers.IO) {
        Files.newInputStream(path).buffered(bufferSize).use { input ->
            val buffer = ByteArray(bufferSize)
            while (true) { val n = input.read(buffer); if (n < 0) break; consume(buffer, n) }
        }
    }
}

class Sha256FingerprintStrategy : FingerprintStrategy {
    override suspend fun fingerprint(file: ReadableFile): FileFingerprint {
        val md = MessageDigest.getInstance("SHA-256")
        file.readChunks { bytes, count -> md.update(bytes, 0, count) }
        return FileFingerprint(file.size, Digest(DigestAlgorithm.SHA256, md.digest()))
    }
}

class FlowSnapshot(override val metadata: FileCollectionSnapshotMetadata, private val source: () -> Flow<FileEntry>) : FileCollectionSnapshot {
    override fun entries() = source()
}

/** Mounted media can use this provider without changing the domain model. */
class DirectoryCollection(
    override val id: String,
    override val displayName: String,
    private val root: Path,
    private val fingerprints: FingerprintStrategy = Sha256FingerprintStrategy(),
    private val attributeReader: (Path) -> BasicFileAttributes = { path ->
        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    },
) : FileCollection {
    override suspend fun scan(options: ScanOptions, onProgress: suspend (ScanProgress) -> Unit): FileCollectionSnapshot {
        require(root.isDirectory()) { "Not a directory: $root" }
        require(options.algorithm == DigestAlgorithm.SHA256) { "Unsupported digest algorithm: ${options.algorithm}" }

        val spool = Files.createTempFile("filecheck-snapshot-", ".bin").also { it.toFile().deleteOnExit() }
        var discovered = 0L; var totalBytes = 0L; var bytes = 0L; var errors = 0L
        val start = System.nanoTime()
        DataOutputStream(Files.newOutputStream(spool).buffered()).use { output ->
            withContext(Dispatchers.IO) {
                Files.walk(root).use { paths ->
                    val iterator = paths.iterator()
                    while (iterator.hasNext()) {
                        val path = iterator.next()
                        val relative = root.relativize(path).invariantSeparatorsPathString
                        val attributeResult = runCatching { attributes(path) }
                        val before = attributeResult.getOrNull()
                        if (before != null && !before.isRegularFile) continue
                        discovered++
                        if (before != null) totalBytes += before.size()
                        val entry = if (before == null) {
                            val failure = attributeResult.exceptionOrNull()
                            val kind = if (failure is java.nio.file.NoSuchFileException) FileErrorKind.DELETED_DURING_SCAN else FileErrorKind.PERMISSION_DENIED
                            val state = if (failure is java.nio.file.NoSuchFileException) FileEntryState.DELETED else FileEntryState.READ_ERROR
                            errorEntry(path, relative, kind, failure?.message ?: "Cannot read metadata", state)
                        } else try {
                            val fingerprint = fingerprints.fingerprint(JvmReadableFile(path, before.size()))
                            val after = attributes(path)
                            if (!sameFileVersion(before, after)) errorEntry(path, relative, FileErrorKind.CHANGED_DURING_SCAN, "File attributes changed while hashing", FileEntryState.CHANGED)
                            else FileEntry(UUID.randomUUID().toString(), id, relative, path.name, before.size(), fingerprint, FileEntryState.COMPLETE)
                        } catch (e: java.nio.file.NoSuchFileException) {
                            errorEntry(path, relative, FileErrorKind.DELETED_DURING_SCAN, e.message ?: "Deleted", FileEntryState.DELETED)
                        } catch (e: Exception) {
                            errorEntry(path, relative, FileErrorKind.IO, e.message ?: e.javaClass.simpleName)
                        }
                        writeEntry(output, entry)
                        if (entry.state == FileEntryState.COMPLETE) bytes += entry.size else errors++
                        val elapsed = (System.nanoTime() - start).coerceAtLeast(1)
                        onProgress(ScanProgress(ScanStatus.HASHING, relative, discovered, discovered, totalBytes, bytes, bytes * 1_000_000_000 / elapsed, errors))
                    }
                }
            }
        }
        val metadata = FileCollectionSnapshotMetadata(UUID.randomUUID().toString(), id, System.currentTimeMillis(), ScanStatus.COMPLETE, discovered, totalBytes)
        onProgress(ScanProgress(ScanStatus.COMPLETE, discoveredFiles = discovered, completedFiles = discovered, totalBytes = totalBytes, readBytes = bytes, errors = errors))
        return FlowSnapshot(metadata) { flow { DataInputStream(Files.newInputStream(spool).buffered()).use { input -> while (true) { val entry = try { readEntry(input) } catch (_: EOFException) { break }; emit(entry) } } } }
    }

    private fun attributes(path: Path) = attributeReader(path)
    private fun sameFileVersion(a: BasicFileAttributes, b: BasicFileAttributes) = a.size() == b.size() && a.lastModifiedTime() == b.lastModifiedTime() && a.fileKey() == b.fileKey()
    private fun errorEntry(path: Path, relative: String, kind: FileErrorKind, message: String, state: FileEntryState = FileEntryState.READ_ERROR) =
        FileEntry(UUID.randomUUID().toString(), id, relative, path.name, runCatching { path.fileSize() }.getOrDefault(0), null, state, FileReadError(kind, message))
}

private fun DataOutputStream.text(value: String?) { writeBoolean(value != null); if (value != null) writeUTF(value) }
private fun DataInputStream.text(): String? = if (readBoolean()) readUTF() else null
private fun writeEntry(out: DataOutputStream, e: FileEntry) = with(out) {
    writeUTF(e.id); writeUTF(e.collectionId); text(e.relativePath); writeUTF(e.fileName); writeLong(e.size); writeUTF(e.state.name)
    text(e.error?.kind?.name); text(e.error?.message); writeUTF(e.sourceCollectionId)
    writeBoolean(e.fingerprint != null); e.fingerprint?.let { writeUTF(it.digest.algorithm.name); writeInt(it.digest.value.size); write(it.digest.value) }
}
private fun readEntry(input: DataInputStream): FileEntry = with(input) {
    val id = readUTF(); val collection = readUTF(); val path = text(); val name = readUTF(); val size = readLong(); val state = FileEntryState.valueOf(readUTF())
    val errorKind = text(); val errorMessage = text(); val source = readUTF()
    val fingerprint = if (readBoolean()) { val algorithm = DigestAlgorithm.valueOf(readUTF()); val digest = ByteArray(readInt()); readFully(digest); FileFingerprint(size, Digest(algorithm, digest)) } else null
    FileEntry(id, collection, path, name, size, fingerprint, state, errorKind?.let { FileReadError(FileErrorKind.valueOf(it), errorMessage.orEmpty()) }, source)
}

package dev.filecheck.core

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Persistent configuration for a logical collection. */
@Serializable
sealed interface CollectionDefinition { val id: String; val displayName: String }
@Serializable
data class PhysicalCollectionDefinition(override val id: String, override val displayName: String, val provider: String, val location: String) : CollectionDefinition
@Serializable
data class CompositeCollectionDefinition(override val id: String, override val displayName: String, val childIds: List<String>) : CollectionDefinition { init { require(childIds.distinct().size == childIds.size) { "A child collection may only occur once" } } }

enum class DigestAlgorithm { SHA256, BLAKE3 }
/** Content digest with value semantics for its byte array. */
class Digest(val algorithm: DigestAlgorithm, value: ByteArray) {
    val value = value.copyOf()
    override fun equals(other: Any?) = other is Digest && algorithm == other.algorithm && value.contentEquals(other.value)
    override fun hashCode() = 31 * algorithm.hashCode() + value.contentHashCode()
}
data class FileFingerprint(val size: Long, val digest: Digest)
enum class FileEntryState { METADATA, COMPLETE, READ_ERROR, HASH_ERROR, CHANGED, DELETED, SKIPPED }
enum class FileErrorKind { PERMISSION_DENIED, IO, HASH_FAILURE, CHANGED_DURING_SCAN, DELETED_DURING_SCAN, SOURCE_REMOVED }
data class FileReadError(val kind: FileErrorKind, val message: String)
data class FileEntry(val id: String, val collectionId: String, val relativePath: String?, val fileName: String, val size: Long, val fingerprint: FileFingerprint?, val state: FileEntryState, val error: FileReadError? = null, val sourceCollectionId: String = collectionId)
enum class ScanStatus { PENDING, METADATA, HASHING, PAUSED, COMPLETE, CANCELLED, FAILED }
data class FileCollectionSnapshotMetadata(val id: String, val collectionId: String, val createdAtEpochMillis: Long, val status: ScanStatus, val entryCount: Long = 0, val totalSize: Long = 0)
interface FileCollectionSnapshot { val metadata: FileCollectionSnapshotMetadata; fun entries(): Flow<FileEntry> }
data class ScanOptions(val algorithm: DigestAlgorithm = DigestAlgorithm.SHA256, val parallelism: Int = 1, val resumeSnapshotId: String? = null)
data class ScanProgress(val status: ScanStatus, val currentFile: String? = null, val discoveredFiles: Long = 0, val completedFiles: Long = 0, val totalBytes: Long = 0, val readBytes: Long = 0, val bytesPerSecond: Long = 0, val errors: Long = 0)
interface FileCollection { val id: String; val displayName: String; suspend fun scan(options: ScanOptions = ScanOptions(), onProgress: suspend (ScanProgress) -> Unit = {}): FileCollectionSnapshot }
interface ReadableFile { val size: Long; suspend fun readChunks(bufferSize: Int = 256 * 1024, consume: suspend (ByteArray, Int) -> Unit) }
interface FingerprintStrategy { suspend fun fingerprint(file: ReadableFile): FileFingerprint }

data class VerificationTask(val id: String, val referenceCollectionId: String, val candidateCollectionId: String, val policy: ComparisonPolicy)
enum class IdentityPolicy { CONTENT, CONTENT_AND_FILENAME, CONTENT_AND_PATH }
enum class ExtraFilePolicy { REPORT, IGNORE }
enum class UnreadablePolicy { INDETERMINATE, MISMATCH }
data class ComparisonPolicy(val identityPolicy: IdentityPolicy = IdentityPolicy.CONTENT, val extraFilePolicy: ExtraFilePolicy = ExtraFilePolicy.REPORT, val unreadablePolicy: UnreadablePolicy = UnreadablePolicy.INDETERMINATE)
enum class VerificationStatus { MATCH, MISMATCH, INDETERMINATE }
enum class ComparisonEntryStatus { MATCHED, MISSING, EXTRA, COUNT_MISMATCH, READ_ERROR, HASH_ERROR, SKIPPED }
data class ComparisonDetail(val status: ComparisonEntryStatus, val identity: String?, val referenceCount: Long = 0, val candidateCount: Long = 0, val referencePaths: List<String> = emptyList(), val candidateLocations: List<String> = emptyList(), val sourceCollectionIds: List<String> = emptyList(), val message: String? = null)
data class ComparisonSummary(val matchedCount: Long, val missingCount: Long, val extraCount: Long, val countMismatchCount: Long, val unreadableCount: Long, val hashErrorCount: Long)
data class ComparisonResult(val status: VerificationStatus, val summary: ComparisonSummary, val details: List<ComparisonDetail>)

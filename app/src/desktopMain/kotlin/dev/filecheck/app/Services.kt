package dev.filecheck.app

import dev.filecheck.core.*
import dev.filecheck.persistence.SqliteSnapshotRepository
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class CreateVerificationTask { operator fun invoke(referenceId: String, candidateId: String, policy: ComparisonPolicy = ComparisonPolicy()) = VerificationTask(UUID.randomUUID().toString(), referenceId, candidateId, policy) }
class CreateCollection { fun physical(name: String, provider: String, location: String) = PhysicalCollectionDefinition(UUID.randomUUID().toString(), name, provider, location); fun composite(name: String, children: List<String>) = CompositeCollectionDefinition(UUID.randomUUID().toString(), name, children) }
class ScanCollection { suspend operator fun invoke(collection: FileCollection, options: ScanOptions = ScanOptions(), progress: suspend (ScanProgress)->Unit = {}) = collection.scan(options, progress) }
class ResumeScan(private val repository: SqliteSnapshotRepository) { fun completedSnapshot(id: String) = repository.load(id) }
class CompareSnapshots(private val comparator: MultisetComparator = MultisetComparator()) { suspend operator fun invoke(reference: FileCollectionSnapshot, candidate: FileCollectionSnapshot, policy: ComparisonPolicy) = comparator.compare(reference,candidate,policy) }
class LoadVerificationResult { operator fun invoke(result: ComparisonResult) = result }

@Serializable data class ManifestFile(val id:String,val collectionId:String,val sourceCollectionId:String,val path:String?,val filename:String,val size:Long,val algorithm:String,val digestHex:String)
@Serializable data class SnapshotManifest(val schemaVersion:Int=1,val snapshotId:String,val collectionId:String,val createdAt:Long,val hashAlgorithm:String,val entryCount:Long,val totalSize:Long,val files:List<ManifestFile>)
class ExportManifest(private val json: Json = Json { prettyPrint=true }) { suspend operator fun invoke(snapshot: FileCollectionSnapshot, path:Path) { val files=mutableListOf<ManifestFile>();snapshot.entries().collect { e->e.fingerprint?.let { f->files += ManifestFile(e.id,e.collectionId,e.sourceCollectionId,e.relativePath,e.fileName,e.size,f.digest.algorithm.name,f.digest.value.joinToString(""){it.toString(16).padStart(2,'0')}) } };val m=snapshot.metadata;Files.writeString(path,json.encodeToString(SnapshotManifest(1,m.id,m.collectionId,m.createdAtEpochMillis,"SHA256",files.size.toLong(),files.sumOf{it.size},files))) } }
class ImportManifest(private val json:Json=Json { ignoreUnknownKeys=true }) { operator fun invoke(path:Path):FileCollectionSnapshot { val m=json.decodeFromString<SnapshotManifest>(Files.readString(path));val metadata=FileCollectionSnapshotMetadata(m.snapshotId,m.collectionId,m.createdAt,ScanStatus.COMPLETE,m.entryCount,m.totalSize);return dev.filecheck.provider.FlowSnapshot(metadata){flow { m.files.forEach { f->emit(FileEntry(f.id,f.collectionId,f.path,f.filename,f.size,FileFingerprint(f.size,Digest(DigestAlgorithm.valueOf(f.algorithm),f.digestHex.chunked(2).map{it.toInt(16).toByte()}.toByteArray())),FileEntryState.COMPLETE,sourceCollectionId=f.sourceCollectionId)) } }} } }
class ExportReport { operator fun invoke(result:ComparisonResult,path:Path) { Files.writeString(path,buildString { appendLine("status,matched,missing,extra,countMismatch,readError,hashError");result.summary.run { appendLine("${result.status},$matchedCount,$missingCount,$extraCount,$countMismatchCount,$unreadableCount,$hashErrorCount") };appendLine("detailStatus,identity,referenceCount,candidateCount,message");result.details.forEach { appendLine("${it.status},\"${it.identity.orEmpty()}\",${it.referenceCount},${it.candidateCount},\"${it.message.orEmpty()}\"") } }) } }

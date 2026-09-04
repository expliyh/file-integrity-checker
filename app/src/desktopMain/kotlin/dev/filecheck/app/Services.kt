package dev.filecheck.app

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonToken
import dev.filecheck.core.*
import dev.filecheck.persistence.SqliteSnapshotRepository
import dev.filecheck.provider.FlowSnapshot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class CreateVerificationTask { operator fun invoke(referenceId: String, candidateId: String, policy: ComparisonPolicy = ComparisonPolicy()) = VerificationTask(UUID.randomUUID().toString(), referenceId, candidateId, policy) }
class CreateCollection { fun physical(name: String, provider: String, location: String) = PhysicalCollectionDefinition(UUID.randomUUID().toString(), name, provider, location); fun composite(name: String, children: List<String>) = CompositeCollectionDefinition(UUID.randomUUID().toString(), name, children) }
class ScanCollection { suspend operator fun invoke(collection: FileCollection, options: ScanOptions = ScanOptions(), progress: suspend (ScanProgress)->Unit = {}) = collection.scan(options, progress) }
class ResumeScan(private val repository: SqliteSnapshotRepository) { fun completedSnapshot(id: String) = repository.load(id) }
class CompareSnapshots(private val comparator: MultisetComparator = MultisetComparator()) { suspend operator fun invoke(reference: FileCollectionSnapshot, candidate: FileCollectionSnapshot, policy: ComparisonPolicy) = comparator.compare(reference,candidate,policy) }
class LoadVerificationResult { operator fun invoke(result: ComparisonResult) = result }

class ExportManifest(private val factory: JsonFactory = JsonFactory()) {
    suspend operator fun invoke(snapshot: FileCollectionSnapshot, path: Path) {
        Files.newOutputStream(path).buffered().use { output -> factory.createGenerator(output).use { json ->
            val m = snapshot.metadata
            json.writeStartObject(); json.writeNumberField("schemaVersion", 1); json.writeStringField("snapshotId", m.id)
            json.writeStringField("collectionId", m.collectionId); json.writeNumberField("createdAt", m.createdAtEpochMillis)
            json.writeStringField("hashAlgorithm", "SHA256"); json.writeNumberField("entryCount", m.entryCount); json.writeNumberField("totalSize", m.totalSize)
            json.writeArrayFieldStart("files")
            snapshot.entries().collect { e -> e.fingerprint?.let { f ->
                json.writeStartObject(); json.writeStringField("id", e.id); json.writeStringField("collectionId", e.collectionId)
                json.writeStringField("sourceCollectionId", e.sourceCollectionId); if (e.relativePath == null) json.writeNullField("path") else json.writeStringField("path", e.relativePath)
                json.writeStringField("filename", e.fileName); json.writeNumberField("size", e.size); json.writeStringField("algorithm", f.digest.algorithm.name)
                json.writeStringField("digestHex", f.digest.value.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }); json.writeEndObject()
            } }
            json.writeEndArray(); json.writeEndObject()
        } }
    }
}

class ImportManifest(private val factory: JsonFactory = JsonFactory()) {
    operator fun invoke(path: Path): FileCollectionSnapshot {
        val metadata = runBlocking { parse(path, null) }
        return FlowSnapshot(metadata) { flow { parse(path) { emit(it) } } }
    }

    private suspend fun parse(path: Path, consume: (suspend (FileEntry) -> Unit)?): FileCollectionSnapshotMetadata {
        val header = mutableMapOf<String, String>()
        var filesSeen = false
        var parsedEntryCount = 0L
        var parsedTotalSize = 0L
        Files.newInputStream(path).buffered().use { input -> factory.createParser(input).use { parser ->
            require(parser.nextToken() == JsonToken.START_OBJECT) { "Manifest must be a JSON object" }
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                val field = parser.currentName; parser.nextToken()
                if (field == "files") {
                    require(!filesSeen) { "Manifest contains more than one files array" }
                    filesSeen = true
                    require(parser.currentToken == JsonToken.START_ARRAY) { "files must be an array" }
                    while (parser.nextToken() != JsonToken.END_ARRAY) {
                        val values = mutableMapOf<String, String?>()
                        require(parser.currentToken == JsonToken.START_OBJECT) { "file must be an object" }
                        while (parser.nextToken() != JsonToken.END_OBJECT) { val name = parser.currentName; parser.nextToken(); values[name] = if (parser.currentToken == JsonToken.VALUE_NULL) null else parser.valueAsString }
                        val entry = toEntry(values)
                        parsedEntryCount = Math.addExact(parsedEntryCount, 1L)
                        parsedTotalSize = Math.addExact(parsedTotalSize, entry.size)
                        if (consume != null) consume(entry)
                    }
                } else if (parser.currentToken.isScalarValue) header[field] = parser.valueAsString else parser.skipChildren()
            }
        } }
        require(header["schemaVersion"] == "1") { "Unsupported manifest schema ${header["schemaVersion"]}" }
        require(filesSeen) { "Missing manifest field files" }
        val declaredEntryCount = header.required("entryCount").toLong()
        val declaredTotalSize = header.required("totalSize").toLong()
        require(parsedEntryCount == declaredEntryCount) { "Manifest entryCount is $declaredEntryCount but files contains $parsedEntryCount entries" }
        require(parsedTotalSize == declaredTotalSize) { "Manifest totalSize is $declaredTotalSize but files total $parsedTotalSize bytes" }
        return FileCollectionSnapshotMetadata(header.required("snapshotId"), header.required("collectionId"), header.required("createdAt").toLong(), ScanStatus.COMPLETE, declaredEntryCount, declaredTotalSize)
    }

    private fun toEntry(v: Map<String, String?>): FileEntry {
        val hex = v.required("digestHex"); require(hex.length % 2 == 0 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "Invalid digest hexadecimal" }
        val size = v.required("size").toLong(); val digest = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return FileEntry(v.required("id"), v.required("collectionId"), v["path"], v.required("filename"), size, FileFingerprint(size, Digest(DigestAlgorithm.valueOf(v.required("algorithm")), digest)), FileEntryState.COMPLETE, sourceCollectionId = v.required("sourceCollectionId"))
    }
    private fun Map<String, String?>.required(key: String) = requireNotNull(this[key]) { "Missing manifest field $key" }
}

class ExportReport { operator fun invoke(result: ComparisonResult,path:Path) { Files.writeString(path,buildString { appendLine("status,matched,missing,extra,countMismatch,readError,hashError");result.summary.run { appendLine("${result.status},$matchedCount,$missingCount,$extraCount,$countMismatchCount,$unreadableCount,$hashErrorCount") };appendLine("detailStatus,identity,referenceCount,candidateCount,message");result.details.forEach { appendLine("${it.status},\"${it.identity.orEmpty()}\",${it.referenceCount},${it.candidateCount},\"${it.message.orEmpty()}\"") } }) } }

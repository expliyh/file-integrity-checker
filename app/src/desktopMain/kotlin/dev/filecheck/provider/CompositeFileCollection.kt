package dev.filecheck.provider

import dev.filecheck.core.*
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.util.UUID

/** Logical union of uniquely identified children; nested composites are supported. */
class CompositeFileCollection(override val id: String, override val displayName: String, children: List<FileCollection>) : FileCollection {
    private val children = children.also { require(it.map(FileCollection::id).distinct().size == it.size) { "Duplicate child collection id" }; require(it.none { child -> child.id == id }) }
    override suspend fun scan(options: ScanOptions, onProgress: suspend (ScanProgress) -> Unit): FileCollectionSnapshot {
        val snapshots = mutableListOf<FileCollectionSnapshot>(); var files = 0L; var bytes = 0L
        for (child in children) { val snapshot = child.scan(options, onProgress); snapshots += snapshot; files += snapshot.metadata.entryCount; bytes += snapshot.metadata.totalSize }
        val metadata = FileCollectionSnapshotMetadata(UUID.randomUUID().toString(), id, System.currentTimeMillis(), ScanStatus.COMPLETE, files, bytes)
        return FlowSnapshot(metadata) { flow { snapshots.forEach { emitAll(it.entries()) } } }
    }
}

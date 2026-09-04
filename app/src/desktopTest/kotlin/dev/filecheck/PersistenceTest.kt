package dev.filecheck

import dev.filecheck.core.*
import dev.filecheck.persistence.SqliteSnapshotRepository
import dev.filecheck.provider.FlowSnapshot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.*
class PersistenceTest {
    @Test fun snapshotRoundTripsAsRows()=runTest { SqliteSnapshotRepository("jdbc:sqlite::memory:").use { repo->val fp=FileFingerprint(1,Digest(DigestAlgorithm.SHA256,byteArrayOf(1,2)));val entry=FileEntry("e","c","a","a",1,fp,FileEntryState.COMPLETE);val snapshot=FlowSnapshot(FileCollectionSnapshotMetadata("s","c",1,ScanStatus.COMPLETE,1,1)){flowOf(entry)};repo.save(snapshot);val loaded=repo.load("s").entries().toList();assertEquals(1,loaded.size);assertEquals(fp,loaded.single().fingerprint) } }
    @Test fun entryIdsAreScopedToSnapshot()=runTest { SqliteSnapshotRepository("jdbc:sqlite::memory:").use { repo ->
        fun snapshot(id:String, path:String):FileCollectionSnapshot { val entry=FileEntry("shared","c",path,path,1,FileFingerprint(1,Digest(DigestAlgorithm.SHA256,byteArrayOf(1))),FileEntryState.COMPLETE);return FlowSnapshot(FileCollectionSnapshotMetadata(id,"c",1,ScanStatus.COMPLETE,1,1)){flowOf(entry)} }
        repo.save(snapshot("child","child"));repo.save(snapshot("composite","composite"))
        assertEquals("child",repo.load("child").entries().toList().single().relativePath)
        assertEquals("composite",repo.load("composite").entries().toList().single().relativePath)
    } }
    @Test fun sharedChildEntryIdsPreserveCompositeMultiplicity()=runTest { SqliteSnapshotRepository("jdbc:sqlite::memory:").use { repo ->
        val entries = listOf(
            FileEntry("shared", "composite", "first", "same.bin", 1, null, FileEntryState.COMPLETE, sourceCollectionId = "child-1"),
            FileEntry("shared", "composite", "second", "same.bin", 1, null, FileEntryState.COMPLETE, sourceCollectionId = "child-2"),
        )
        repo.save(FlowSnapshot(FileCollectionSnapshotMetadata("s", "composite", 1, ScanStatus.COMPLETE, 2, 2)) { flowOf(*entries.toTypedArray()) })

        val loaded = repo.load("s").entries().toList()
        assertEquals(2, loaded.size)
        assertEquals(setOf("child-1", "child-2"), loaded.map { it.sourceCollectionId }.toSet())
    } }
    @Test fun replacingSnapshotRemovesOldEntriesAndFingerprints()=runTest { SqliteSnapshotRepository("jdbc:sqlite::memory:").use { repo ->
        fun snapshot(entries: List<FileEntry>) = FlowSnapshot(FileCollectionSnapshotMetadata("s", "c", 1, ScanStatus.COMPLETE, entries.size.toLong(), entries.sumOf { it.size })) { flowOf(*entries.toTypedArray()) }
        val fingerprint = FileFingerprint(1, Digest(DigestAlgorithm.SHA256, byteArrayOf(1)))
        repo.save(snapshot(listOf(
            FileEntry("kept", "c", "kept", "kept", 1, fingerprint, FileEntryState.COMPLETE),
            FileEntry("removed", "c", "removed", "removed", 1, fingerprint, FileEntryState.COMPLETE),
        )))

        repo.save(snapshot(listOf(FileEntry("kept", "c", "kept", "kept", 1, null, FileEntryState.METADATA))))

        val loaded = repo.load("s").entries().toList()
        assertEquals(listOf("kept"), loaded.map { it.id })
        assertNull(loaded.single().fingerprint)
    } }
}

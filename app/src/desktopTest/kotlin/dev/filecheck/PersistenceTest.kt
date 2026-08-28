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
}

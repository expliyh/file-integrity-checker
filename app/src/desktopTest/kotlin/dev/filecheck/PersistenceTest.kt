package dev.filecheck

import dev.filecheck.core.*
import dev.filecheck.persistence.SqliteSnapshotRepository
import dev.filecheck.provider.FlowSnapshot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.*
class PersistenceTest { @Test fun snapshotRoundTripsAsRows()=runTest { SqliteSnapshotRepository("jdbc:sqlite::memory:").use { repo->val fp=FileFingerprint(1,Digest(DigestAlgorithm.SHA256,byteArrayOf(1,2)));val entry=FileEntry("e","c","a","a",1,fp,FileEntryState.COMPLETE);val snapshot=FlowSnapshot(FileCollectionSnapshotMetadata("s","c",1,ScanStatus.COMPLETE,1,1)){flowOf(entry)};repo.save(snapshot);val loaded=repo.load("s").entries().toList();assertEquals(1,loaded.size);assertEquals(fp,loaded.single().fingerprint) } } }

package dev.filecheck

import dev.filecheck.core.*
import dev.filecheck.provider.*
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

class ComparisonTest {
    private fun entry(path:String, content:String, collection:String="c", state:FileEntryState=FileEntryState.COMPLETE):FileEntry { val bytes=java.security.MessageDigest.getInstance("SHA-256").digest(content.toByteArray());return FileEntry(path,collection,path,path.substringAfterLast('/'),content.length.toLong(),if(state==FileEntryState.COMPLETE) FileFingerprint(content.length.toLong(),Digest(DigestAlgorithm.SHA256,bytes)) else null,state,if(state==FileEntryState.READ_ERROR) FileReadError(FileErrorKind.IO,"unreadable") else null) }
    private fun snapshot(id:String, entries:Iterable<FileEntry>, status: ScanStatus = ScanStatus.COMPLETE)=FlowSnapshot(FileCollectionSnapshotMetadata(id,id,0,status)){flow { entries.forEach { emit(it) } }}
    @Test fun differentTreesAndRenameMatchByContent()=runTest { val a=snapshot("a",listOf(entry("A/file1","one"),entry("B/file2","two")));val b=snapshot("b",listOf(entry("X/renamed","one"),entry("Y/Z/file2","two")));assertEquals(VerificationStatus.MATCH,MultisetComparator().compare(a,b).status);assertEquals(VerificationStatus.MISMATCH,MultisetComparator().compare(a,b,ComparisonPolicy(IdentityPolicy.CONTENT_AND_FILENAME)).status) }
    @Test fun duplicateIsMultisetAndExtraReported()=runTest { val a=snapshot("a",listOf(entry("a","same"),entry("b","same")));val b=snapshot("b",listOf(entry("x","same"),entry("extra","other")));val result=MultisetComparator().compare(a,b);assertEquals(1,result.summary.missingCount);assertEquals(1,result.summary.extraCount);assertEquals(2,result.summary.countMismatchCount) }
    @Test fun unreadableIsIndeterminate()=runTest { val result=MultisetComparator().compare(snapshot("a",listOf(entry("a","same"))),snapshot("b",listOf(entry("b","",state=FileEntryState.READ_ERROR))));assertEquals(VerificationStatus.INDETERMINATE,result.status);assertEquals(1,result.summary.unreadableCount) }
    @Test fun completeEntryWithoutFingerprintIsIndeterminate()=runTest {
        val invalidEntry = FileEntry("invalid", "c", "missing-hash", "missing-hash", 1, null, FileEntryState.COMPLETE)

        val result = MultisetComparator().compare(snapshot("a", listOf(invalidEntry)), snapshot("b", emptyList()))

        assertEquals(VerificationStatus.INDETERMINATE, result.status)
        assertEquals(1, result.summary.hashErrorCount)
        assertEquals(ComparisonEntryStatus.HASH_ERROR, result.details.single().status)
    }
    @Test fun incompleteAndUnhashedSnapshotsAreIndeterminate()=runTest {
        assertEquals(VerificationStatus.INDETERMINATE, MultisetComparator().compare(snapshot("a", emptyList(), ScanStatus.CANCELLED), snapshot("b", emptyList())).status)
        val metadataOnly = snapshot("a", listOf(entry("a", "", state = FileEntryState.METADATA)))
        val result = MultisetComparator().compare(metadataOnly, snapshot("b", emptyList()))
        assertEquals(VerificationStatus.INDETERMINATE, result.status)
        assertEquals(ComparisonEntryStatus.SKIPPED, result.details.single().status)
    }
    @Test fun compositeUnifiesChildrenAndRejectsDuplicate() = runTest {
        fun child(childId: String, vararg values: String): FileCollection = object : FileCollection {
            override val id = childId
            override val displayName = childId
            override suspend fun scan(options: ScanOptions, onProgress: suspend (ScanProgress) -> Unit) = snapshot(childId, values.mapIndexed { i, v -> entry("$childId/$i", v, childId) })
        }
        val one = child("one", "A"); val two = child("two", "B", "C")
        val composite = CompositeFileCollection("all", "all", listOf(one, two))
        val ref = snapshot("ref", listOf(entry("x", "A"), entry("y", "B"), entry("z", "C")))
        assertEquals(VerificationStatus.MATCH, MultisetComparator().compare(ref, composite.scan()).status)
        assertFailsWith<IllegalArgumentException> { CompositeFileCollection("bad", "bad", listOf(one, one)) }
    }
    @Test fun emptyDirectoriesDoNotProduceEntries()=runTest { val root=Files.createTempDirectory("empty");Files.createDirectories(root.resolve("empty/nested"));val snapshot=DirectoryCollection("d","d",root).scan();assertEquals(0,snapshot.metadata.entryCount);assertEquals(VerificationStatus.MATCH,MultisetComparator().compare(snapshot,snapshot).status) }
    @Test fun unsupportedAlgorithmIsRejected()=runTest { val root=Files.createTempDirectory("algorithm");assertFailsWith<IllegalArgumentException> { DirectoryCollection("d","d",root).scan(ScanOptions(DigestAlgorithm.BLAKE3)) } }
    @Test fun sameSizeMutationDuringHashIsDetected()=runTest {
        val root=Files.createTempDirectory("mutation"); val path=root.resolve("file"); Files.writeString(path,"first")
        val strategy = object : FingerprintStrategy { override suspend fun fingerprint(file: ReadableFile): FileFingerprint { file.readChunks { _, _ -> }; Thread.sleep(5); Files.writeString(path,"other"); return FileFingerprint(file.size,Digest(DigestAlgorithm.SHA256,byteArrayOf(1))) } }
        val scanned=DirectoryCollection("d","d",root,strategy).scan().entries().toList().single()
        assertEquals(FileEntryState.CHANGED,scanned.state)
    }
    @Test fun failedTypeProbeProducesUncertainEntry()=runTest {
        val root=Files.createTempDirectory("probe"); val path=root.resolve("vanished"); Files.writeString(path,"data")
        val reader:(java.nio.file.Path)->BasicFileAttributes = { candidate ->
            if (candidate == path) throw NoSuchFileException(candidate.toString())
            Files.readAttributes(candidate, BasicFileAttributes::class.java)
        }
        val snapshot=DirectoryCollection("d","d",root,attributeReader=reader).scan()
        val entry=snapshot.entries().toList().single()
        assertEquals(FileEntryState.DELETED,entry.state)
        assertEquals(FileErrorKind.DELETED_DURING_SCAN,entry.error?.kind)
        assertEquals(1,snapshot.metadata.entryCount)
    }
    @Test fun comparatorConsumesLargeFlow()=runTest { val large=(0 until 10_500).asSequence().map { entry("p/$it","value-$it") }.asIterable();val result=MultisetComparator().compare(snapshot("a",large),snapshot("b",large));assertEquals(10_500,result.summary.matchedCount);assertEquals(VerificationStatus.MATCH,result.status) }
    @Test fun pathNormalizationHandlesSeparatorsAndDots() { assertEquals("a/c",normalizePath("a\\b/.././c"));assertEquals("a/c",normalizePath("A/C",false)) }
}

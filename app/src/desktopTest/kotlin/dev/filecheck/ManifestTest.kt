package dev.filecheck

import dev.filecheck.app.ExportManifest
import dev.filecheck.app.ImportManifest
import dev.filecheck.core.*
import dev.filecheck.provider.FlowSnapshot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ManifestTest {
    @Test fun unsignedDigestRoundTripsThroughStreamingManifest() = runTest {
        val digest = byteArrayOf(0x80.toByte(), 0xff.toByte(), 0x01)
        val entry = FileEntry("e", "c", "a", "a", 3, FileFingerprint(3, Digest(DigestAlgorithm.SHA256, digest)), FileEntryState.COMPLETE)
        val snapshot = FlowSnapshot(FileCollectionSnapshotMetadata("s", "c", 1, ScanStatus.COMPLETE, 1, 3)) { flowOf(entry) }
        val path = Files.createTempFile("manifest", ".json")
        ExportManifest()(snapshot, path)
        val loaded = ImportManifest()(path).entries().toList().single()
        assertContentEquals(digest, loaded.fingerprint!!.digest.value)
        assertEquals("80ff01", Files.readString(path).substringAfter("\"digestHex\":\"").substringBefore('"'))
    }

    @Test fun rejectsManifestWhenDeclaredCountDoesNotMatchFiles() {
        val path = Files.createTempFile("manifest-count", ".json")
        Files.writeString(path, """{"schemaVersion":1,"snapshotId":"s","collectionId":"c","createdAt":1,"entryCount":1,"totalSize":0,"files":[]}""")
        assertFailsWith<IllegalArgumentException> { ImportManifest()(path) }
    }

    @Test fun rejectsManifestWhenDeclaredSizeDoesNotMatchFiles() {
        val path = Files.createTempFile("manifest-size", ".json")
        Files.writeString(path, """{"schemaVersion":1,"snapshotId":"s","collectionId":"c","createdAt":1,"entryCount":1,"totalSize":4,"files":[{"id":"e","collectionId":"c","sourceCollectionId":"c","path":"a","filename":"a","size":3,"algorithm":"SHA256","digestHex":"01"}]}""")
        assertFailsWith<IllegalArgumentException> { ImportManifest()(path) }
    }

    @Test fun rejectsManifestWithoutFilesArray() {
        val path = Files.createTempFile("manifest-files", ".json")
        Files.writeString(path, """{"schemaVersion":1,"snapshotId":"s","collectionId":"c","createdAt":1,"entryCount":0,"totalSize":0}""")
        assertFailsWith<IllegalArgumentException> { ImportManifest()(path) }
    }
}

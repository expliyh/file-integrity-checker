package dev.filecheck.persistence

import dev.filecheck.core.*
import dev.filecheck.provider.FlowSnapshot
import kotlinx.coroutines.flow.flow
import java.sql.Connection
import java.sql.DriverManager

/** Versioned SQLite store. Entry identities are local to a snapshot, as required for composite snapshots. */
class SqliteSnapshotRepository(databaseUrl: String) : AutoCloseable {
    private val db: Connection = DriverManager.getConnection(databaseUrl)
    init { migrate() }

    private fun migrate() = db.createStatement().use { s ->
        s.executeUpdate("CREATE TABLE IF NOT EXISTS schema_version(version INTEGER PRIMARY KEY)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS verification_session(id TEXT PRIMARY KEY, reference_collection_id TEXT, candidate_collection_id TEXT, status TEXT, created_at INTEGER)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS collection_definition(id TEXT PRIMARY KEY, kind TEXT NOT NULL, display_name TEXT NOT NULL, config_json TEXT NOT NULL)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS collection_snapshot(id TEXT PRIMARY KEY, collection_id TEXT NOT NULL, created_at INTEGER NOT NULL, status TEXT NOT NULL, entry_count INTEGER, total_size INTEGER)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS snapshot_source(snapshot_id TEXT, source_collection_id TEXT, status TEXT, PRIMARY KEY(snapshot_id,source_collection_id))")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS file_entry(snapshot_id TEXT NOT NULL, id TEXT NOT NULL, collection_id TEXT NOT NULL, source_collection_id TEXT NOT NULL, path TEXT, filename TEXT NOT NULL, size INTEGER NOT NULL, state TEXT NOT NULL, error_kind TEXT, error_message TEXT, PRIMARY KEY(snapshot_id,id))")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS file_fingerprint(snapshot_id TEXT NOT NULL, entry_id TEXT NOT NULL, algorithm TEXT NOT NULL, digest BLOB NOT NULL, size INTEGER NOT NULL, PRIMARY KEY(snapshot_id,entry_id), FOREIGN KEY(snapshot_id,entry_id) REFERENCES file_entry(snapshot_id,id))")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS scan_progress(snapshot_id TEXT PRIMARY KEY, status TEXT, completed_files INTEGER, read_bytes INTEGER, updated_at INTEGER)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS comparison_run(id TEXT PRIMARY KEY, reference_snapshot_id TEXT, candidate_snapshot_id TEXT, policy TEXT, status TEXT, created_at INTEGER)")
        s.executeUpdate("CREATE TABLE IF NOT EXISTS comparison_result(run_id TEXT, identity TEXT, status TEXT, reference_count INTEGER, candidate_count INTEGER)")
        s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_entry_snapshot ON file_entry(snapshot_id)")
        s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_entry_identity ON file_entry(snapshot_id,size,filename,path,source_collection_id)")
        s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_fingerprint_group ON file_fingerprint(size,algorithm,digest)")
        s.executeUpdate("INSERT OR IGNORE INTO schema_version VALUES(2)")
    }

    suspend fun save(snapshot: FileCollectionSnapshot) {
        db.autoCommit = false
        try {
            db.prepareStatement("INSERT OR REPLACE INTO collection_snapshot VALUES(?,?,?,?,?,?)").use { p -> snapshot.metadata.run { p.setString(1,id);p.setString(2,collectionId);p.setLong(3,createdAtEpochMillis);p.setString(4,status.name);p.setLong(5,entryCount);p.setLong(6,totalSize) };p.executeUpdate() }
            snapshot.entries().collect { e ->
                db.prepareStatement("INSERT OR REPLACE INTO file_entry VALUES(?,?,?,?,?,?,?,?,?,?)").use { p -> p.setString(1,snapshot.metadata.id);p.setString(2,e.id);p.setString(3,e.collectionId);p.setString(4,e.sourceCollectionId);p.setString(5,e.relativePath);p.setString(6,e.fileName);p.setLong(7,e.size);p.setString(8,e.state.name);p.setString(9,e.error?.kind?.name);p.setString(10,e.error?.message);p.executeUpdate() }
                e.fingerprint?.let { f -> db.prepareStatement("INSERT OR REPLACE INTO file_fingerprint VALUES(?,?,?,?,?)").use { p -> p.setString(1,snapshot.metadata.id);p.setString(2,e.id);p.setString(3,f.digest.algorithm.name);p.setBytes(4,f.digest.value);p.setLong(5,f.size);p.executeUpdate() } }
            }
            db.commit()
        } catch (e: Exception) { db.rollback(); throw e } finally { db.autoCommit = true }
    }

    fun load(id: String): FileCollectionSnapshot {
        val metadata = db.prepareStatement("SELECT * FROM collection_snapshot WHERE id=?").use { p -> p.setString(1,id); p.executeQuery().use { r -> require(r.next()) { "Unknown snapshot $id" }; FileCollectionSnapshotMetadata(id,r.getString("collection_id"),r.getLong("created_at"),ScanStatus.valueOf(r.getString("status")),r.getLong("entry_count"),r.getLong("total_size")) } }
        return FlowSnapshot(metadata) { flow {
            db.prepareStatement("SELECT e.*,f.algorithm,f.digest FROM file_entry e LEFT JOIN file_fingerprint f ON f.snapshot_id=e.snapshot_id AND f.entry_id=e.id WHERE e.snapshot_id=?").use { p ->
                p.setString(1,id); p.fetchSize=512; p.executeQuery().use { r -> while(r.next()) {
                    val algorithm=r.getString("algorithm")
                    emit(FileEntry(r.getString("id"),r.getString("collection_id"),r.getString("path"),r.getString("filename"),r.getLong("size"),algorithm?.let { FileFingerprint(r.getLong("size"),Digest(DigestAlgorithm.valueOf(it),r.getBytes("digest"))) },FileEntryState.valueOf(r.getString("state")),r.getString("error_kind")?.let { FileReadError(FileErrorKind.valueOf(it),r.getString("error_message")) },r.getString("source_collection_id")))
                } }
            }
        } }
    }
    override fun close() = db.close()
}

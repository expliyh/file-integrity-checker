# Architecture

Dependencies point inward: Compose/application → providers/persistence → core interfaces. Core knows only Collection → Snapshot → FileEntry → Fingerprint → Comparison and has no UI, SQL, filesystem, or platform API.

**An optical disc is not a core domain concept.** It is a `FileCollection` provider/platform adapter. A mounted volume currently reuses `DirectoryCollection`; native media APIs remain outside core. Reference and candidate are roles on `VerificationTask`, never collection subclasses.

Snapshots expose `Flow<FileEntry>` and can be SQLite-backed. The comparator consumes those flows and retains counts per distinct identity rather than all entries. Composites expose child flows as one logical snapshot and preserve `sourceCollectionId`.

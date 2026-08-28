# Data model

Migration 1 creates `verification_session`, `collection_definition`, `collection_snapshot`, `snapshot_source`, `file_entry`, `file_fingerprint`, `scan_progress`, `comparison_run`, and `comparison_result`. Fingerprints are separate rows, not a JSON blob. Indexes cover snapshot scans, size/name/path/source lookups and `(size, algorithm, digest)` grouping.

`collection_snapshot.status` and per-entry state allow incomplete work to survive restarts. Completed snapshots reload offline. `snapshot_source` records composite child completion; `scan_progress` is the resume checkpoint. A provider should match unchanged metadata to an existing COMPLETE entry before hashing it again.

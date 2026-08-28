# Manifest format

Version 1 JSON contains `schemaVersion`, `snapshotId`, `collectionId`, `createdAt`, `hashAlgorithm`, `entryCount`, `totalSize`, and `files`. Each file records IDs, source collection, display path/name, size, algorithm, and hexadecimal digest. Unknown fields are accepted on import. SQLite remains the working store; manifests are portable, offline snapshot artifacts. Future large-manifest work will replace the current JSON list encoder with token streaming without changing the schema.

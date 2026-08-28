# Provider development

Implement `FileCollection.scan`, emit metadata progress before hashing, hash through fixed-size chunks, and return a replayable/persistable Flow snapshot. Keep Compose out of providers and platform APIs out of common code. Assign a stable provider collection ID and preserve the physical `sourceCollectionId`. Concurrency belongs in `ScanOptions`/the provider: seek-sensitive media should use sequential reading.

## Optical provider entry point

Start with `platform/optical/OpticalDriveAdapter` for drive enumeration, label/mount-point lookup, mount, and eject implementations per OS. Pass its mount point into `DirectoryCollection`. Later sector/image readers can be separate providers; neither approach changes comparison. Removal maps to `SOURCE_REMOVED`, never to a missing file.

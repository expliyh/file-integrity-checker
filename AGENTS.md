# Engineering guide

- Keep the core domain storage-, platform-, database-, and UI-agnostic. Media names belong only in providers/platform adapters.
- File equality is a **multiset** operation; every feature and test must preserve duplicate counts.
- Providers implement `FileCollection` and expose snapshots as `Flow<FileEntry>` without leaking provider details into comparison code.
- Add tests for behavioral changes and run the corresponding Gradle test tasks after editing code.
- Do not load file contents, snapshots, or manifests into a single unbounded byte buffer/list.

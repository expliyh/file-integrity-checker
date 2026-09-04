# Verification algorithm

1. Stream reference entries and increment an identity counter.
2. Stream candidate entries and increment its counter.
3. Diff the union of identity keys using counts, never set membership.
4. Emit missing/extra/count-mismatch details with sampled paths and physical source IDs.
5. Any read/hash/changed/deleted uncertainty yields `INDETERMINATE` by default; known count differences yield `MISMATCH`; otherwise `MATCH`.

Identity is size plus algorithm and digest, optionally prefixed by filename or normalized relative path. `/`, `\`, `.`, and `..` are normalized only for path mode. Provider policy determines whether case folding is appropriate. Memory is proportional to unique identities, and SQLite implementations can replace aggregation with `GROUP BY size, hash` for million-entry snapshots.

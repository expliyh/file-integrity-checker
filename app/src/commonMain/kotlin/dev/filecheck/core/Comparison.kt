package dev.filecheck.core

import kotlinx.coroutines.flow.collect

/** Normalizes separators and dot segments. Case folding is explicit, since collection provenance determines semantics. */
fun normalizePath(path: String, caseSensitive: Boolean = true): String {
    val parts = mutableListOf<String>()
    path.replace('\\', '/').split('/').forEach { p -> when (p) { "", "." -> Unit; ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex); else -> parts += p } }
    val normalized = parts.joinToString("/")
    return if (caseSensitive) normalized else normalized.lowercase()
}

private fun ByteArray.hex() = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
private fun FileEntry.identity(policy: IdentityPolicy): String? {
    val fp = fingerprint ?: return null
    val base = "${fp.size}:${fp.digest.algorithm}:${fp.digest.value.hex()}"
    return when (policy) { IdentityPolicy.CONTENT -> base; IdentityPolicy.CONTENT_AND_FILENAME -> "$fileName:$base"; IdentityPolicy.CONTENT_AND_PATH -> "${normalizePath(relativePath ?: fileName)}:$base" }
}
private data class Bucket(var count: Long = 0, val paths: MutableList<String> = mutableListOf(), val sources: MutableSet<String> = mutableSetOf())

/** Streaming multiset comparator: entries are consumed incrementally; memory is proportional to distinct identities. */
class MultisetComparator {
    suspend fun compare(reference: FileCollectionSnapshot, candidate: FileCollectionSnapshot, policy: ComparisonPolicy = ComparisonPolicy()): ComparisonResult {
        val left = linkedMapOf<String, Bucket>(); val right = linkedMapOf<String, Bucket>(); val errors = mutableListOf<ComparisonDetail>()
        val incompleteSnapshot = reference.metadata.status != ScanStatus.COMPLETE || candidate.metadata.status != ScanStatus.COMPLETE
        suspend fun consume(snapshot: FileCollectionSnapshot, target: MutableMap<String, Bucket>, candidateSide: Boolean) = snapshot.entries().collect { entry ->
            when (entry.state) {
                FileEntryState.READ_ERROR, FileEntryState.CHANGED, FileEntryState.DELETED -> errors += ComparisonDetail(ComparisonEntryStatus.READ_ERROR, null, message = entry.error?.message ?: entry.state.name, candidateLocations = if (candidateSide) listOfNotNull(entry.relativePath) else emptyList())
                FileEntryState.HASH_ERROR -> errors += ComparisonDetail(ComparisonEntryStatus.HASH_ERROR, null, message = entry.error?.message)
                FileEntryState.METADATA, FileEntryState.SKIPPED -> errors += ComparisonDetail(ComparisonEntryStatus.SKIPPED, null, message = entry.error?.message ?: entry.state.name, candidateLocations = if (candidateSide) listOfNotNull(entry.relativePath) else emptyList())
                FileEntryState.COMPLETE -> {
                    val key = entry.identity(policy.identityPolicy)
                    if (key == null) {
                        errors += ComparisonDetail(
                            status = ComparisonEntryStatus.HASH_ERROR,
                            identity = null,
                            message = "Complete entry has no fingerprint",
                            candidateLocations = if (candidateSide) listOfNotNull(entry.relativePath) else emptyList(),
                        )
                    } else {
                        target.getOrPut(key) { Bucket() }.apply {
                            count++
                            entry.relativePath?.let { if (paths.size < 20) paths += it }
                            sources += entry.sourceCollectionId
                        }
                    }
                }
            }
        }
        consume(reference, left, false); consume(candidate, right, true)
        val details = mutableListOf<ComparisonDetail>(); var matched = 0L; var missing = 0L; var extra = 0L; var mismatches = 0L
        (left.keys + right.keys).forEach { key -> val l = left[key]?.count ?: 0; val r = right[key]?.count ?: 0; matched += minOf(l, r); if (l != r) { if (l > r) missing += l-r else extra += r-l; mismatches++; details += ComparisonDetail(if (l == 0L) ComparisonEntryStatus.EXTRA else if (r == 0L) ComparisonEntryStatus.MISSING else ComparisonEntryStatus.COUNT_MISMATCH, key, l, r, left[key]?.paths.orEmpty(), right[key]?.paths.orEmpty(), right[key]?.sources?.toList().orEmpty()) } }
        details += errors
        if (policy.extraFilePolicy == ExtraFilePolicy.IGNORE) { extra = 0; details.removeAll { it.status == ComparisonEntryStatus.EXTRA } }
        val unreadable = errors.count { it.status == ComparisonEntryStatus.READ_ERROR || it.status == ComparisonEntryStatus.SKIPPED }.toLong(); val hashErrors = errors.count { it.status == ComparisonEntryStatus.HASH_ERROR }.toLong()
        val status = if (incompleteSnapshot || errors.any { it.status == ComparisonEntryStatus.SKIPPED } || ((unreadable + hashErrors) > 0 && policy.unreadablePolicy == UnreadablePolicy.INDETERMINATE)) VerificationStatus.INDETERMINATE else if (missing > 0 || extra > 0 || (unreadable + hashErrors > 0)) VerificationStatus.MISMATCH else VerificationStatus.MATCH
        return ComparisonResult(status, ComparisonSummary(matched, missing, extra, mismatches, unreadable, hashErrors), details)
    }
}

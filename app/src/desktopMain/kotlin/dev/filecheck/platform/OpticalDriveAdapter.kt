package dev.filecheck.platform

import java.nio.file.Path

/** Platform boundary for native optical-volume operations; comparison code never depends on it. */
interface OpticalDriveAdapter {
    suspend fun drives(): List<MountedVolume>
    suspend fun eject(id: String): Result<Unit>
}
data class MountedVolume(val id: String, val label: String?, val mountPoint: Path?)

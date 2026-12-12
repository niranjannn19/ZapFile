package app.zapfile.core.matrix

import app.zapfile.core.model.FileFormat

/**
 * What this phone's hardware can really do. Some formats need a special chip or codec
 * (for example HEIC needs an HEVC encoder), so a tool only appears when the phone has it.
 * The app fills this in by asking Android; tests use [Everything].
 */
interface DeviceSupport {
    /** Can the phone open files of this format? */
    fun canRead(format: FileFormat): Boolean = true

    /** Can the phone create files of this format? */
    fun canWrite(format: FileFormat): Boolean = true

    /** Can the phone run this tool (for tools that are not simple format changes)? */
    fun canRun(operationId: String): Boolean = true

    companion object {
        /** A phone that can do everything. Used in tests and as the default. */
        val Everything = object : DeviceSupport {}
    }
}

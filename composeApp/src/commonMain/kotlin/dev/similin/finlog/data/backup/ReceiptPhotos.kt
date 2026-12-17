package dev.similin.finlog.data.backup

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/**
 * The receipt photos in this app's storage. Expenses store absolute paths, which
 * differ between phones, so backups know each photo by its file name only.
 */
class ReceiptPhotos(private val directory: String) {

    fun nameOf(path: String): String = path.substringAfterLast('/')

    fun pathOf(name: String): String = Path(directory, name).toString()

    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    fun read(path: String): ByteArray = SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() }

    /** Written beside the target and moved into place, so an interrupted write never looks like a photo. */
    fun write(path: String, bytes: ByteArray) {
        SystemFileSystem.createDirectories(Path(directory))
        val partial = Path("$path.part")
        SystemFileSystem.sink(partial).buffered().use { it.write(bytes) }
        SystemFileSystem.atomicMove(partial, Path(path))
    }

    /** Every file in the folder, half-written ones included. */
    fun names(): Set<String> {
        val folder = Path(directory)
        return if (SystemFileSystem.exists(folder)) SystemFileSystem.list(folder).map { it.name }.toSet() else emptySet()
    }

    fun delete(path: String) = SystemFileSystem.delete(Path(path), mustExist = false)
}

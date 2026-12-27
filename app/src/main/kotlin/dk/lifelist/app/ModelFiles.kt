package dk.lifelist.app

import android.content.Context
import java.io.File

/**
 * A bundled model, as a file ONNX Runtime can map.
 *
 * In `noBackupFilesDir`, because these used to sit beside the life list and Google's backup
 * stores 25 MB or nothing. 484 MB of models that every APK already carries meant the list
 * itself was never backed up at all (§97).
 */
object ModelFiles {

    fun materialise(context: Context, asset: String): File {
        val destination = File(context.noBackupFilesDir, asset)
        val expected = context.assets.openFd(asset).use { it.length }

        // Moved rather than copied for anyone updating: same disk, so it costs nothing.
        val old = File(context.filesDir, asset)
        if (old.exists()) {
            if (destination.length() != expected && old.length() == expected) old.renameTo(destination)
            old.delete()
        }
        File(context.filesDir, "$asset.tmp").delete()

        // Size is the version check: a new APK ships a different model, and a partial copy
        // from a kill mid-write does not match either.
        if (destination.exists() && destination.length() == expected) return destination

        val temporary = File(context.noBackupFilesDir, "$asset.tmp")
        context.assets.open(asset).use { input ->
            temporary.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
        }
        check(temporary.renameTo(destination)) { "could not move $asset into place" }
        return destination
    }
}

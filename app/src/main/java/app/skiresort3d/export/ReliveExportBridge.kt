package app.skiresort3d.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

class ReliveExportBridge(private val context: Context) {
    private val lock = Any()
    private var activeFile: File? = null
    private var activeStream: OutputStream? = null
    private var activeMimeType: String = "video/mp4"
    private var pendingGpxXml: String? = null
    private var pendingGpxName: String = "track.gpx"

    companion object {
        internal fun sanitizeFileName(raw: String, fallback: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.')
            return base.ifEmpty { fallback }.take(80)
        }
    }

    private fun exportDir(): File {
        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun start(metaJson: String) {
        val obj = JSONObject(metaJson)
        val fileName = sanitizeFileName(obj.optString("filename", "replay.mp4"), "replay.mp4")
        val mimeType = obj.optString("mimeType", "video/mp4").ifBlank { "video/mp4" }
        val gpxXml = if (obj.has("gpxXml") && !obj.isNull("gpxXml")) obj.optString("gpxXml") else null
        val gpxName = sanitizeFileName(obj.optString("gpxFilename", "track.gpx"), "track.gpx")

        synchronized(lock) {
            abortLocked(deleteIncompleteFile = true)
            val outFile = File(exportDir(), fileName)
            val stream = BufferedOutputStream(FileOutputStream(outFile), 64 * 1024)
            activeMimeType = mimeType
            pendingGpxXml = gpxXml
            pendingGpxName = gpxName
            activeFile = outFile
            activeStream = stream
        }
    }

    fun appendBytes(chunk: ByteArray) {
        synchronized(lock) {
            activeStream?.write(chunk)
        }
    }

    fun appendBase64Chunk(base64Chunk: String) {
        val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
        appendBytes(bytes)
    }

    fun finishAndShare() {
        val videoFile: File
        val mimeType: String
        val gpxText: String?
        val gpxName: String

        synchronized(lock) {
            val currentFile = activeFile ?: return
            gpxText = pendingGpxXml
            gpxName = pendingGpxName
            try {
                activeStream?.use { it.flush() }
            } finally {
                activeStream = null
                activeFile = null
                pendingGpxXml = null
            }
            videoFile = currentFile
            mimeType = activeMimeType
        }

        val authority = "${context.packageName}.fileprovider"
        val videoUri: Uri = FileProvider.getUriForFile(context, authority, videoFile)

        val intent = if (!gpxText.isNullOrBlank()) {
            val gpxFile = File(exportDir(), gpxName)
            gpxFile.writeText(gpxText, Charsets.UTF_8)
            val gpxUri = FileProvider.getUriForFile(context, authority, gpxFile)
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(videoUri, gpxUri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, videoUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val chooser = Intent.createChooser(intent, "Share 3D Replay").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun abort() {
        synchronized(lock) {
            abortLocked(deleteIncompleteFile = true)
        }
    }

    private fun abortLocked(deleteIncompleteFile: Boolean) {
        try {
            activeStream?.close()
        } catch (_: Exception) {
        }
        activeStream = null
        val partial = activeFile
        activeFile = null
        pendingGpxXml = null
        if (deleteIncompleteFile && partial != null && partial.exists()) {
            runCatching { partial.delete() }
        }
    }
}

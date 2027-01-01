package com.sunnyssh.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.sunnyssh.app.integration.DiscoveryFile
import com.sunnyssh.app.integration.KeyDiscovery
import java.io.ByteArrayOutputStream
import java.io.InputStream

data class SafListing(
    val label: String,
    val files: List<DiscoveryFile>,
    val error: String? = null,
    val truncated: Boolean = false
)

/**
 * Lists candidate files in a user-granted Storage Access Framework tree.
 * Reads file bytes only to derive metadata and to hold in-memory material for
 * explicit per-item approval. Never lists unrelated files.
 */
class SafDiscoverySource(private val context: Context) {
    fun list(treeUri: Uri): SafListing {
        val resolver = context.contentResolver
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return SafListing("Granted folder", emptyList(), "Invalid folder grant.")
        }
        val label = queryDisplayName(treeUri, rootDocId)?.let { "Granted folder: $it" } ?: "Granted folder"
        val files = mutableListOf<DiscoveryFile>()
        val queue = ArrayDeque<Pair<String, Int>>()
        val relative = mutableMapOf<String, String>()
        queue.add(rootDocId to 0)
        relative[rootDocId] = ""
        var visitedDirs = 0
        var visitedDocs = 0
        var truncated = false
        try {
            while (queue.isNotEmpty() && files.size < MAX_FILES) {
                if (visitedDirs >= MAX_DIRS || visitedDocs >= MAX_DOCS) {
                    truncated = true
                    break
                }
                val (parentId, depth) = queue.removeFirst()
                visitedDirs++
                val parentRel = relative[parentId].orEmpty()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        visitedDocs++
                        if (visitedDocs > MAX_DOCS || files.size >= MAX_FILES) {
                            truncated = true
                            break
                        }
                        if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) continue
                        val docId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: continue
                        val mime = cursor.getString(mimeIdx) ?: ""
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                        val relPath = if (parentRel.isEmpty()) name else "$parentRel/$name"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < MAX_DEPTH && name.lowercase() !in SKIP_DIRS) {
                                if (visitedDirs + queue.size < MAX_DIRS) {
                                    relative[docId] = relPath
                                    queue.add(docId to (depth + 1))
                                } else {
                                    truncated = true
                                }
                            }
                        } else if (KeyDiscovery.isCandidateFileName(name)) {
                            if (size > KeyDiscovery.MAX_FILE_BYTES) continue
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val pathLabel = "$label/$relPath"
                            files.add(
                                DiscoveryFile(
                                    name = name,
                                    pathLabel = pathLabel,
                                    readBytes = { readBytes(fileUri) }
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            return SafListing(label, emptyList(), "Access to this folder was revoked. Grant it again or remove it.")
        } catch (_: Exception) {
            return SafListing(label, emptyList(), "Could not read this granted folder.")
        }
        return SafListing(label, files, null, truncated)
    }

    private fun queryDisplayName(treeUri: Uri, docId: String): String? {
        return try {
            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readBytes(uri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                readCapped(input, KeyDiscovery.MAX_FILE_BYTES)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readCapped(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_DEPTH = 4
        private const val MAX_FILES = 200
        private const val MAX_DIRS = 200
        private const val MAX_DOCS = 4000
        private val SKIP_DIRS = setOf(
            ".git", "node_modules", "__pycache__", "cache", "tmp", "logs", "log", ".thumbnails",
            "android", "dcim", "pictures", "movies", "music", "podcasts", "ringtones", "alarms",
            "notifications", "recordings", "whatsapp", "telegram"
        )
    }
}

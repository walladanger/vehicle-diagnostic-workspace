package com.openicar.diagnostic.records

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.text.SimpleDateFormat
import com.openicar.diagnostic.ExportNaming
import java.util.Date
import java.util.Locale

class ComboRecordRepository(
    private val context: Context? = null,
    private val now: () -> Date = { Date() }
) {
    fun list(treeUri: Uri): List<ComboRecordSummary> {
        val appContext = requireNotNull(context)
        val root = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: throw ComboRecordException.Storage("The selected folder is unavailable.")
        val rootNode = AndroidRecordNode(appContext.contentResolver, root)
        val rootIsRecord = isRecordFolder(rootNode)
        return list(rootNode).map { summary ->
            summary.copy(
                uri = treeUri.buildUpon()
                    .fragment(if (rootIsRecord) ROOT_RECORD else summary.folderName)
                    .build()
                    .toString()
            )
        }
    }

    fun load(recordUri: Uri): ComboRecordDocument {
        val appContext = requireNotNull(context)
        val folderName = recordUri.fragment
        val baseUri = recordUri.buildUpon().fragment(null).build()
        val root = DocumentFile.fromTreeUri(appContext, baseUri)
        val document = when {
            root == null -> DocumentFile.fromSingleUri(appContext, baseUri)
            folderName.isNullOrEmpty() || folderName == ROOT_RECORD -> root
            else -> root.findFile(folderName)
        }
            ?: throw ComboRecordException.Storage("The selected record folder is unavailable.")
        return load(AndroidRecordNode(appContext.contentResolver, document))
    }

    fun save(treeUri: Uri, document: ComboRecordDocument): Uri {
        val appContext = requireNotNull(context)
        val root = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: throw ComboRecordException.Storage("The selected export folder is unavailable.")
        return Uri.parse(save(AndroidRecordNode(appContext.contentResolver, root), document).uri)
    }

    internal fun list(root: RecordNode): List<ComboRecordSummary> {
        val candidates = if (isRecordFolder(root)) {
            listOf(root)
        } else {
            root.children().filter { it.isDirectory && isRecordFolder(it) }
        }
        return candidates.mapNotNull { node ->
            try {
                val document = load(node)
                ComboRecordSummary(node.uri, node.name, document.info)
            } catch (_: ComboRecordException) {
                null
            }
        }.sortedByDescending { it.info.recordTime }
    }

    internal fun load(node: RecordNode): ComboRecordDocument {
        val info = node.find(INFO_FILE) ?: throw ComboRecordException.MissingFile(INFO_FILE)
        val data = node.find(DATA_FILE) ?: throw ComboRecordException.MissingFile(DATA_FILE)
        return ComboRecordCodec.read(info.readBytes(), data.readBytes())
    }

    internal fun save(root: RecordNode, document: ComboRecordDocument): RecordNode {
        val baseName = if (context != null) {
            ExportNaming.stampedStem(context, "combo-record", now())
        } else {
            // Fallback for tests that don't inject a Context
            val dateStr = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now())
            "combo-record-vunknown-$dateStr"
        }
        var folderName = baseName
        var suffix = 2
        while (root.find(folderName) != null) {
            folderName = "$baseName ($suffix)"
            suffix++
        }
        val folder = root.createDirectory(folderName)
        val files = ComboRecordCodec.write(
            document.copy(
                info = document.info.copy(recordTime = folderName, recordTotal = document.rows.size)
            )
        )
        folder.writeFile(DATA_FILE, files.dataBytes)
        folder.writeFile(INFO_FILE, files.infoBytes)
        return folder
    }

    private fun isRecordFolder(node: RecordNode): Boolean =
        node.isDirectory && node.find(INFO_FILE) != null && node.find(DATA_FILE) != null

    companion object {
        const val INFO_FILE = "combo_info.dat"
        const val DATA_FILE = "combo_data.dat"
        private const val ROOT_RECORD = "."
    }
}

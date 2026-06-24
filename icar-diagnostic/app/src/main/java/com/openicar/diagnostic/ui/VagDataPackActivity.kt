package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.vag.VagDataPack
import com.openicar.diagnostic.vag.VagDataPackRepository
import com.openicar.diagnostic.vag.VagNativeCapabilities
import java.util.Locale

class VagDataPackActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var detailText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vag_data_pack)

        statusText = findViewById(R.id.statusText)
        detailText = findViewById(R.id.detailText)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.folderButton).setOnClickListener { chooseFolder() }

        preferences().getString(KEY_URI, null)?.let { inspect(Uri.parse(it)) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val flags = data.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        contentResolver.takePersistableUriPermission(uri, flags)
        preferences().edit().putString(KEY_URI, uri.toString()).apply()
        inspect(uri)
    }

    private fun chooseFolder() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            },
            REQUEST_FOLDER
        )
    }

    private fun inspect(uri: Uri) {
        statusText.text = "Inspecting data pack..."
        detailText.text = ""
        Thread {
            try {
                val pack = VagDataPackRepository(this).inspect(uri)
                runOnUiThread { render(pack) }
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Data pack unavailable"
                    detailText.text = error.message ?: "Unable to inspect the selected folder."
                }
            }
        }.start()
    }

    private fun render(pack: VagDataPack) {
        statusText.text = if (pack.isComplete) {
            "${pack.version} data pack ready"
        } else {
            "${pack.version} data pack incomplete"
        }
        val missing = if (pack.missingFiles.isEmpty()) {
            "Required files: all ${pack.files.count { it.required }} present"
        } else {
            "Missing: ${pack.missingFiles.joinToString()}"
        }
        detailText.text = """
            Folder: ${pack.folderName}
            Files: ${pack.files.size}
            Size: ${String.format(Locale.US, "%.2f MiB", pack.totalBytes / 1048576.0)}
            Menu build: ${pack.menuBuildTime.ifBlank { "Unknown" }}
            Language build: ${pack.languageBuildTime.ifBlank { "Unknown" }}
            $missing

            Integration status
            Read-only data-pack access is enabled. Vehicle communication remains disabled.
            These encoded tables still require a verified decoding engine, adapter transport,
            diagnostic session management, and bench-tested command safety controls.

            Native protocols: ${VagNativeCapabilities.protocols.joinToString()}
            Candidate adapter endpoints: ${VagNativeCapabilities.candidateEndpoints.joinToString()}
            Safety gate: identification, DTC reads, data reads, and tester-present only
        """.trimIndent()
    }

    private fun preferences() =
        getSharedPreferences("vag_data_pack", MODE_PRIVATE)

    companion object {
        private const val REQUEST_FOLDER = 701
        private const val KEY_URI = "tree_uri"
    }
}

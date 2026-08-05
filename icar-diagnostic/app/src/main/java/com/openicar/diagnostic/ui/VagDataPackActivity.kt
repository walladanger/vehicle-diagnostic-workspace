package com.openicar.diagnostic.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.vag.EcuVariantsDecoder
import com.openicar.diagnostic.vag.VagDataPack
import com.openicar.diagnostic.vag.VagDataPackInspector
import com.openicar.diagnostic.vag.VagDataPackRepository
import com.openicar.diagnostic.vag.VagNativeCapabilities
import com.openicar.diagnostic.vag.VagPackDecoder
import com.openicar.diagnostic.vag.ZipVagDataSource
import java.io.File
import java.util.Locale

class VagDataPackActivity : InsetAwareActivity() {
    private lateinit var statusText: TextView
    private lateinit var detailText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vag_data_pack)

        statusText = findViewById(R.id.statusText)
        detailText = findViewById(R.id.detailText)
        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.folderButton).setOnClickListener { chooseFolder() }

        // A folder the user picked wins; otherwise inspect the pack bundled in the app.
        preferences().getString(KEY_URI, null)?.let { inspect(Uri.parse(it)) } ?: inspectBundled()
    }

    /**
     * Inspect the VAG pack shipped inside the app (assets/vag/VAG.zip), reading it straight
     * from the zip so nothing has to be unpacked. Also decodes a short sample of the English
     * text database as proof the content is readable.
     */
    private fun inspectBundled() {
        statusText.text = "Inspecting bundled data pack..."
        detailText.text = ""
        Thread {
            try {
                val zip = File(cacheDir, "vag-pack.zip")
                if (!zip.exists() || zip.length() == 0L) {
                    assets.open("vag/VAG.zip").use { input ->
                        zip.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                ZipVagDataSource(zip).use { source ->
                    val pack = VagDataPackInspector.inspect(source)
                    val sample = VagPackDecoder
                        .extractStrings(source.readPrefix("VAG_EN.vdb", 262_144), minLength = 6)
                        .filter { s -> s.any(Char::isLetter) }
                        .take(8)
                    val variants = EcuVariantsDecoder.decode(source.readFile("EcuVariantsLib.bin"))
                    runOnUiThread { render(pack, sample, variants) }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Bundled data pack unavailable"
                    detailText.text = error.message ?: "Unable to read the bundled VAG pack."
                }
            }
        }.start()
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
                val repository = VagDataPackRepository(this)
                val pack = repository.inspect(uri)
                val variants = runCatching { repository.readEcuVariants(uri) }.getOrDefault(emptyList())
                runOnUiThread { render(pack, variants = variants) }
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Data pack unavailable"
                    detailText.text = error.message ?: "Unable to inspect the selected folder."
                }
            }
        }.start()
    }

    private fun render(pack: VagDataPack, sample: List<String> = emptyList(), variants: List<String> = emptyList()) {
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
        val decoded = if (sample.isEmpty()) "" else buildString {
            append("\n\nDecoded text sample (from VAG_EN)\n")
            sample.forEach { append("• ").append(it).append('\n') }
        }
        val variantSummary = if (variants.isEmpty()) "" else buildString {
            append("\n\nECU/software variants (EcuVariantsLib)\n")
            append("${variants.size} variants decoded, ${variants.distinct().size} unique\n")
            variants.distinct().take(8).forEach { append("• ").append(it).append('\n') }
        }
        detailText.text = ("""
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
        """.trimIndent() + decoded + variantSummary)
    }

    private fun preferences() =
        getSharedPreferences("vag_data_pack", MODE_PRIVATE)

    companion object {
        private const val REQUEST_FOLDER = 701
        private const val KEY_URI = "tree_uri"
    }
}

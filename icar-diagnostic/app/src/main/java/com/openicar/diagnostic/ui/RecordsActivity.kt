package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.records.ComboRecordException
import com.openicar.diagnostic.records.ComboRecordRepository

class RecordsActivity : Activity() {
    private lateinit var repository: ComboRecordRepository
    private lateinit var adapter: RecordListAdapter
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_records)

        repository = ComboRecordRepository(this)
        adapter = RecordListAdapter(this, emptyList())
        statusText = findViewById(R.id.statusText)

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.folderButton).setOnClickListener { chooseFolder() }
        findViewById<ListView>(R.id.recordList).apply {
            adapter = this@RecordsActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                startActivity(
                    Intent(this@RecordsActivity, RecordViewerActivity::class.java)
                        .putExtra(RecordViewerActivity.EXTRA_RECORD_URI, this@RecordsActivity.adapter.getItem(position).uri)
                )
            }
        }

        RecordFolderPreferences.get(this)?.let(::loadFolder)
            ?: run { statusText.text = getString(R.string.no_records) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val flags = data.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            statusText.text = "The selected provider did not grant persistent folder access."
        }
        RecordFolderPreferences.set(this, uri)
        loadFolder(uri)
    }

    override fun onResume() {
        super.onResume()
        RecordFolderPreferences.get(this)?.let(::loadFolder)
    }

    private fun chooseFolder() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            },
            REQUEST_FOLDER
        )
    }

    private fun loadFolder(uri: Uri) {
        statusText.text = "Loading records..."
        Thread {
            try {
                val records = repository.list(uri)
                runOnUiThread {
                    adapter.submitList(records)
                    statusText.text = if (records.isEmpty()) {
                        "No complete ComboRecord bundles were found in this folder."
                    } else {
                        "${records.size} ComboRecord bundle${if (records.size == 1) "" else "s"}"
                    }
                }
            } catch (error: ComboRecordException) {
                runOnUiThread {
                    adapter.submitList(emptyList())
                    statusText.text = error.message
                }
            } catch (error: SecurityException) {
                runOnUiThread {
                    adapter.submitList(emptyList())
                    statusText.text =
                        "Folder access was revoked. Choose the folder again in Android settings."
                }
            }
        }.start()
    }

    companion object {
        private const val REQUEST_FOLDER = 601
    }
}

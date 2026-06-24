package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.data.ServiceCatalog

class ServiceCatalogActivity : Activity() {
    private lateinit var adapter: ServiceListAdapter
    private lateinit var resultCount: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_service_catalog)

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        resultCount = findViewById(R.id.resultCount)
        adapter = ServiceListAdapter(this, ServiceCatalog.all)

        findViewById<ListView>(R.id.serviceList).apply {
            adapter = this@ServiceCatalogActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val service = this@ServiceCatalogActivity.adapter.getItem(position)
                startActivity(
                    Intent(this@ServiceCatalogActivity, ServiceDetailActivity::class.java)
                        .putExtra(ServiceDetailActivity.EXTRA_SERVICE_CODE, service.code)
                )
            }
        }

        findViewById<EditText>(R.id.searchInput).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                filter(value?.toString().orEmpty())
            }
            override fun afterTextChanged(value: Editable?) = Unit
        })

        filter("")
    }

    private fun filter(query: String) {
        val normalized = query.trim()
        val filtered = ServiceCatalog.all.filter {
            normalized.isEmpty() ||
                it.code.contains(normalized, ignoreCase = true) ||
                it.name.contains(normalized, ignoreCase = true) ||
                it.group.contains(normalized, ignoreCase = true)
        }
        adapter.submitList(filtered)
        resultCount.text = "${filtered.size} service options"
    }
}

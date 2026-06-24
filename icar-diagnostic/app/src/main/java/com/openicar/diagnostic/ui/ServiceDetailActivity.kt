package com.openicar.diagnostic.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.data.ServiceCatalog

class ServiceDetailActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_service_detail)

        val code = intent.getStringExtra(EXTRA_SERVICE_CODE).orEmpty()
        val service = ServiceCatalog.find(code)
        if (service == null) {
            finish()
            return
        }

        findViewById<Button>(R.id.backButton).setOnClickListener { finish() }
        findViewById<TextView>(R.id.codeText).text = service.code
        findViewById<TextView>(R.id.titleText).text = service.name
        findViewById<TextView>(R.id.groupText).text = service.group
        findViewById<TextView>(R.id.optionsText).text = service.options
        findViewById<TextView>(R.id.riskText).text = if (service.isHighRisk) {
            "High-risk routine: require explicit confirmation, verified prerequisites, " +
                "and a tested recovery path before hardware execution."
        } else {
            "Hardware execution remains disabled until a verified manufacturer plugin is installed."
        }
        findViewById<Button>(R.id.simulateButton).setOnClickListener {
            startActivity(
                Intent(this, DiagnosticSimulatorActivity::class.java)
                    .putExtra(DiagnosticSimulatorActivity.EXTRA_SERVICE_CODE, service.code)
            )
        }
    }

    companion object {
        const val EXTRA_SERVICE_CODE = "serviceCode"
    }
}

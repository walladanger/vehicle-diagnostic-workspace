package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.openicar.diagnostic.R

class MainActivity : InsetAwareActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.profileText).text =
            "Signed in as ${AccountPreferences.displayName(this)}"

        findViewById<View>(R.id.diagnosticsCard).setOnClickListener {
            startActivity(Intent(this, VehicleDetectionActivity::class.java))
        }
        findViewById<View>(R.id.serviceCard).setOnClickListener {
            startActivity(Intent(this, ServiceCatalogActivity::class.java))
        }
        findViewById<View>(R.id.simulatorCard).setOnClickListener {
            startActivity(
                Intent(this, DiagnosticSimulatorActivity::class.java)
                    .putExtra(DiagnosticSimulatorActivity.EXTRA_SERVICE_CODE, "DEMO")
            )
        }
        findViewById<View>(R.id.recordsCard).setOnClickListener {
            startActivity(Intent(this, RecordsActivity::class.java))
        }
        findViewById<View>(R.id.vagDataCard).setOnClickListener {
            startActivity(Intent(this, VagDataPackActivity::class.java))
        }
        findViewById<View>(R.id.settingsCard).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }
}

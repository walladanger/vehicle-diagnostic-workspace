package com.openicar.diagnostic.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.openicar.diagnostic.R

class GarageActivity : InsetAwareActivity() {
    private lateinit var repository: GarageRepository
    private lateinit var listContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = GarageRepository(this)
        setContentView(buildLayout())
        renderVehicles()
    }

    override fun onResume() {
        super.onResume()
        renderVehicles()
    }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.chrome))
            setPadding(dp(20), dp(20), dp(20), 0)
        }
        root.addView(
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
                addView(Button(context).apply {
                    text = "Close"
                    isAllCaps = false
                    setOnClickListener { finish() }
                }, LinearLayout.LayoutParams(dp(92), dp(48)))
                addView(TextView(context).apply {
                    text = "Garage"
                    setTextColor(getColor(R.color.chrome_text))
                    textSize = 24f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(dp(14), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Button(context).apply {
                    text = "Scan"
                    isAllCaps = false
                    setOnClickListener {
                        startActivity(
                            Intent(this@GarageActivity, VehicleDashboardActivity::class.java)
                                .putExtra(VehicleDashboardActivity.EXTRA_START_CONNECTING, true)
                        )
                    }
                }, LinearLayout.LayoutParams(dp(86), dp(48)))
            }
        )
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(24))
        }
        root.addView(
            ScrollView(this).apply { addView(listContainer) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        return root
    }

    private fun renderVehicles() {
        listContainer.removeAllViews()
        val vehicles = repository.list().ifEmpty {
            listOf(repository.connectedOrDefault())
        }
        val activeVin = repository.activeVehicle().vin
        vehicles.forEach { vehicle ->
            val selected = vehicle.vin == activeVin
            listContainer.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = getDrawable(R.drawable.garage_vehicle_background)
                    foreground = if (selected) getDrawable(R.drawable.panel_selected_foreground) else null
                    setPadding(dp(18), dp(16), dp(18), dp(16))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        repository.select(vehicle.vin)
                        startActivity(Intent(this@GarageActivity, VehicleDashboardActivity::class.java))
                    }
                    setOnLongClickListener {
                        if (vehicle.identityLocked) showRenameDialog(vehicle) else showUnsavedNotice()
                        true
                    }
                    addView(TextView(context).apply {
                        text = vehicle.displayName
                        setTextColor(getColor(R.color.chrome_text))
                        textSize = 20f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = buildString {
                            if (vehicle.manufacturer.isNotBlank()) append(vehicle.manufacturer).append("  ")
                            if (vehicle.year.isNotBlank()) append(vehicle.year).append("  ")
                            append("VIN ").append(vehicle.vin)
                            if (vehicle.identityLocked) append("  🔒")
                        }
                        setTextColor(getColor(R.color.muted_dim))
                        textSize = 13f
                        setPadding(0, dp(4), 0, dp(6))
                    })
                    addView(VehicleHeroView(context).apply {
                        alpha = 0.98f
                        setVehicle(vehicle.vin)
                    }, LinearLayout.LayoutParams.MATCH_PARENT, dp(145))
                    if (vehicle.notes.isNotBlank()) {
                        addView(TextView(context).apply {
                            text = vehicle.notes
                            setTextColor(getColor(R.color.muted_dim))
                            textSize = 12f
                        })
                    }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(252)).apply {
                    bottomMargin = dp(14)
                }
            )
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showRenameDialog(vehicle: GarageVehicle) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(0))
        }
        val nameField = EditText(this).apply {
            setText(vehicle.name)
            hint = "Custom name (e.g. \"My VW CC\")"
        }
        val notesField = EditText(this).apply {
            setText(vehicle.notes)
            hint = "Notes (optional)"
        }
        val yearField = EditText(this).apply {
            setText(vehicle.year)
            hint = "Year (optional, e.g. 2014)"
        }
        val locked = TextView(this).apply {
            text = "VIN ${vehicle.vin}\nManufacturer ${vehicle.manufacturer.ifBlank { "—" }}\n" +
                "These fields come from the OBD scan and cannot be changed."
            setTextColor(getColor(R.color.muted_dim))
            textSize = 12f
            setPadding(0, dp(12), 0, dp(8))
        }
        container.addView(nameField)
        container.addView(yearField)
        container.addView(notesField)
        container.addView(locked)
        AlertDialog.Builder(this)
            .setTitle("Edit vehicle")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                repository.rename(
                    vehicle.vin,
                    nameField.text.toString().trim(),
                    notesField.text.toString().trim(),
                    yearField.text.toString().trim()
                )
                renderVehicles()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showUnsavedNotice() {
        AlertDialog.Builder(this)
            .setTitle("No scan yet")
            .setMessage(
                "Run a vehicle scan from the home screen so the app can read the VIN. " +
                    "Once a VIN is recorded, long-press the card to give it a name."
            )
            .setPositiveButton("OK", null)
            .show()
    }
}

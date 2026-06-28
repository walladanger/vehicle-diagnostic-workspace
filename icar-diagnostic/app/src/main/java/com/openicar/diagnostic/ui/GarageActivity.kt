package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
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
                        startActivity(Intent(this@GarageActivity, VehicleDetectionActivity::class.java))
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
                    addView(TextView(context).apply {
                        text = vehicle.displayName
                        setTextColor(getColor(R.color.chrome_text))
                        textSize = 20f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = buildString {
                            if (vehicle.year.isNotBlank()) append(vehicle.year).append("  ")
                            append("VIN ").append(vehicle.vin)
                        }
                        setTextColor(getColor(R.color.muted_dim))
                        textSize = 13f
                        setPadding(0, dp(4), 0, dp(6))
                    })
                    addView(ShowroomCarView(context).apply { alpha = 0.98f }, LinearLayout.LayoutParams.MATCH_PARENT, dp(145))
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
}

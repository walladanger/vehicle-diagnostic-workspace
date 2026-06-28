package com.openicar.diagnostic.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.openicar.diagnostic.R

class VehicleSelectionActivity : InsetAwareActivity() {
    private lateinit var manufacturerButtons: List<Button>
    private lateinit var tabs: Map<Region, TextView>
    private lateinit var regionTitle: TextView
    private lateinit var regionDetail: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vehicle_selection)

        findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        manufacturerButtons = listOf(
            findViewById(R.id.volkswagenButton),
            findViewById(R.id.audiButton),
            findViewById(R.id.skodaButton),
            findViewById(R.id.seatButton),
            findViewById(R.id.bentleyButton),
            findViewById(R.id.lamborghiniButton),
            findViewById(R.id.manButton),
            findViewById(R.id.obdButton)
        )
        tabs = mapOf(
            Region.EUROPE to findViewById(R.id.europeTab),
            Region.ASIA to findViewById(R.id.asiaTab),
            Region.AMERICA to findViewById(R.id.americaTab)
        )
        regionTitle = findViewById(R.id.regionTitle)
        regionDetail = findViewById(R.id.regionDetail)

        tabs.forEach { (region, tab) ->
            tab.setOnClickListener { showRegion(region) }
        }
        showRegion(Region.EUROPE)
    }

    private fun showRegion(region: Region) {
        val content = regionContent.getValue(region)
        regionTitle.text = content.title
        regionDetail.text = content.detail
        tabs.forEach { (tabRegion, tab) ->
            val selected = tabRegion == region
            tab.setTextColor(getColor(if (selected) R.color.chrome_text else R.color.muted_dim))
            tab.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        manufacturerButtons.zip(content.manufacturers).forEach { (button, manufacturer) ->
            button.text = "${manufacturer.code}\n${manufacturer.name}"
            button.setOnClickListener {
                startActivity(
                    Intent(this, ServiceCatalogActivity::class.java)
                        .putExtra(ServiceCatalogActivity.EXTRA_MANUFACTURER, manufacturer.name)
                )
            }
        }
    }

    private enum class Region { EUROPE, ASIA, AMERICA }

    private data class Manufacturer(val code: String, val name: String)
    private data class RegionContent(
        val title: String,
        val detail: String,
        val manufacturers: List<Manufacturer>
    )

    private val regionContent = mapOf(
        Region.EUROPE to RegionContent(
            "European coverage",
            "Choose a European manufacturer to browse available functions.",
            listOf(
                Manufacturer("VW", "Volkswagen"),
                Manufacturer("AU", "Audi"),
                Manufacturer("SK", "Skoda"),
                Manufacturer("SE", "SEAT"),
                Manufacturer("BE", "Bentley"),
                Manufacturer("LA", "Lamborghini"),
                Manufacturer("MAN", "MAN"),
                Manufacturer("OBD", "Generic OBD-II")
            )
        ),
        Region.ASIA to RegionContent(
            "Asian coverage",
            "Choose an Asian manufacturer to browse available functions.",
            listOf(
                Manufacturer("HO", "Honda"),
                Manufacturer("TY", "Toyota"),
                Manufacturer("NI", "Nissan"),
                Manufacturer("MZ", "Mazda"),
                Manufacturer("MI", "Mitsubishi"),
                Manufacturer("SU", "Subaru"),
                Manufacturer("HY", "Hyundai"),
                Manufacturer("KI", "Kia")
            )
        ),
        Region.AMERICA to RegionContent(
            "American coverage",
            "Choose an American manufacturer to browse available functions.",
            listOf(
                Manufacturer("FO", "Ford"),
                Manufacturer("CH", "Chevrolet"),
                Manufacturer("CR", "Chrysler"),
                Manufacturer("DO", "Dodge"),
                Manufacturer("JE", "Jeep"),
                Manufacturer("CA", "Cadillac"),
                Manufacturer("BU", "Buick"),
                Manufacturer("LI", "Lincoln")
            )
        )
    )
}

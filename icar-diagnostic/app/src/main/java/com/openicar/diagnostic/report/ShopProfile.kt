package com.openicar.diagnostic.report

import android.content.Context

/**
 * The shop / owner details printed at the top of a customer report.
 *
 * Everything is optional. An unconfigured profile still produces a valid report — it just
 * prints the app's own name instead of a letterhead, which is the right behaviour for a
 * hobbyist scanning their own car rather than a garage handing a customer a receipt.
 */
data class ShopProfile(
    val name: String = "",
    val strapline: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = ""
) {
    /** True once there is at least a name to print. */
    val isConfigured: Boolean get() = name.isNotBlank()

    /** The heading line for the report — the shop name, or a sensible fallback. */
    fun heading(): String = name.ifBlank { DEFAULT_HEADING }

    /**
     * The contact lines to print under the heading, blanks omitted. Phone and email share a
     * line when both are present, because a letterhead with one item per line looks sparse.
     */
    fun contactLines(): List<String> = buildList {
        strapline.takeIf { it.isNotBlank() }?.let { add(it) }
        address.takeIf { it.isNotBlank() }?.let { add(it) }
        val contact = listOf(phone, email).filter { it.isNotBlank() }
        if (contact.isNotEmpty()) add(contact.joinToString("  •  "))
    }

    companion object {
        const val DEFAULT_HEADING = "Vehicle Diagnostic Report"
    }
}

/** Stores the [ShopProfile] in SharedPreferences. */
object ShopProfilePreferences {
    private const val FILE = "shop_profile"
    private const val KEY_NAME = "name"
    private const val KEY_STRAPLINE = "strapline"
    private const val KEY_PHONE = "phone"
    private const val KEY_EMAIL = "email"
    private const val KEY_ADDRESS = "address"

    fun load(context: Context): ShopProfile {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return ShopProfile(
            name = prefs.getString(KEY_NAME, "").orEmpty(),
            strapline = prefs.getString(KEY_STRAPLINE, "").orEmpty(),
            phone = prefs.getString(KEY_PHONE, "").orEmpty(),
            email = prefs.getString(KEY_EMAIL, "").orEmpty(),
            address = prefs.getString(KEY_ADDRESS, "").orEmpty()
        )
    }

    fun save(context: Context, profile: ShopProfile) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_NAME, profile.name.trim())
            .putString(KEY_STRAPLINE, profile.strapline.trim())
            .putString(KEY_PHONE, profile.phone.trim())
            .putString(KEY_EMAIL, profile.email.trim())
            .putString(KEY_ADDRESS, profile.address.trim())
            .apply()
    }
}

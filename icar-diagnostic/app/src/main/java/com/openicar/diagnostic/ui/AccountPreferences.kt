package com.openicar.diagnostic.ui

import android.content.Context
import android.util.Base64
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom

object AccountPreferences {
    private const val FILE = "local_account"
    private const val KEY_USERNAME = "username"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_SIGNED_IN = "signed_in"
    private const val KEY_REQUIRE_PIN = "require_pin_on_launch"
    private const val KEY_SAFETY_CONFIRMATION = "safety_confirmation"
    private const val KEY_REGION = "preferred_region"

    fun hasAccount(context: Context): Boolean =
        preferences(context).contains(KEY_PIN_HASH)

    fun createAccount(
        context: Context,
        displayName: String,
        username: String,
        pin: String,
        staySignedIn: Boolean
    ) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        preferences(context).edit()
            .putString(KEY_DISPLAY_NAME, displayName.trim())
            .putString(KEY_USERNAME, username.trim())
            .putString(KEY_PIN_SALT, encode(salt))
            .putString(KEY_PIN_HASH, encode(hash(pin, salt)))
            .putBoolean(KEY_SIGNED_IN, staySignedIn)
            .putBoolean(KEY_REQUIRE_PIN, false)
            .putBoolean(KEY_SAFETY_CONFIRMATION, true)
            .putString(KEY_REGION, "Europe")
            .apply()
    }

    fun verify(context: Context, username: String, pin: String): Boolean {
        val storedUsername = username(context)
        val salt = decode(preferences(context).getString(KEY_PIN_SALT, null) ?: return false)
        val expected = decode(preferences(context).getString(KEY_PIN_HASH, null) ?: return false)
        return storedUsername.equals(username.trim(), ignoreCase = true) &&
            MessageDigest.isEqual(expected, hash(pin, salt))
    }

    fun updatePin(context: Context, pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        preferences(context).edit()
            .putString(KEY_PIN_SALT, encode(salt))
            .putString(KEY_PIN_HASH, encode(hash(pin, salt)))
            .apply()
    }

    fun username(context: Context): String =
        preferences(context).getString(KEY_USERNAME, "").orEmpty()

    fun displayName(context: Context): String {
        val stored = preferences(context).getString(KEY_DISPLAY_NAME, "").orEmpty().trim()
        if (stored.isEmpty()) return "Garage Driver"
        return runCatching { URLDecoder.decode(stored, Charsets.UTF_8.name()) }.getOrDefault(stored)
    }

    fun isSignedIn(context: Context): Boolean =
        preferences(context).getBoolean(KEY_SIGNED_IN, false)

    fun setSignedIn(context: Context, value: Boolean) {
        preferences(context).edit().putBoolean(KEY_SIGNED_IN, value).apply()
    }

    fun requirePinOnLaunch(context: Context): Boolean =
        preferences(context).getBoolean(KEY_REQUIRE_PIN, false)

    fun setRequirePinOnLaunch(context: Context, value: Boolean) {
        preferences(context).edit().putBoolean(KEY_REQUIRE_PIN, value).apply()
    }

    fun requireSafetyConfirmation(context: Context): Boolean =
        preferences(context).getBoolean(KEY_SAFETY_CONFIRMATION, true)

    fun setRequireSafetyConfirmation(context: Context, value: Boolean) {
        preferences(context).edit().putBoolean(KEY_SAFETY_CONFIRMATION, value).apply()
    }

    fun preferredRegion(context: Context): String =
        preferences(context).getString(KEY_REGION, "Europe") ?: "Europe"

    fun setPreferredRegion(context: Context, value: String) {
        preferences(context).edit().putString(KEY_REGION, value).apply()
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        return digest.digest(pin.toByteArray(Charsets.UTF_8))
    }

    private fun encode(value: ByteArray): String =
        Base64.encodeToString(value, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray =
        Base64.decode(value, Base64.NO_WRAP)
}

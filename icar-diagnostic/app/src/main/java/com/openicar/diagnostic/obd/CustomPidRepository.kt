package com.openicar.diagnostic.obd

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CustomPidDefinition(
    val name: String,
    val mode: String,
    val pid: String,
    val unit: String,
    val minimum: Double,
    val maximum: Double,
    val byteCount: Int,
    val formula: String
) {
    val command: String get() = mode + pid
}

object CustomPidRepository {
    private const val FILE = "custom_pids"
    private const val KEY_ITEMS = "items"

    fun load(context: Context): List<CustomPidDefinition> {
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, "[]")
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                array.getJSONObject(index).toDefinition()
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, items: List<CustomPidDefinition>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_ITEMS, array.toString())
            .apply()
    }

    fun validate(definition: CustomPidDefinition): String? {
        if (definition.name.isBlank()) return "PID name is required."
        validateHex(definition.mode, 2)?.let { return "Mode: $it" }
        validateHex(definition.pid, allowBlank = false)?.let { return "PID: $it" }
        if (definition.unit.isBlank()) return "Unit is required."
        if (definition.byteCount !in 1..8) return "Byte count must be 1-8."
        if (definition.minimum >= definition.maximum) return "Minimum must be below maximum."
        val sample = ByteArray(definition.byteCount) { (it + 1).toByte() }
        return runCatching { CustomPidFormula.evaluate(definition.formula, sample) }
            .fold(onSuccess = { null }, onFailure = { it.message ?: "Formula is invalid." })
    }

    private fun validateHex(value: String, maxLength: Int = 8, allowBlank: Boolean = false): String? {
        val compact = value.trim()
        if (compact.isBlank()) return if (allowBlank) null else "required."
        if (compact.length > maxLength) return "maximum length is $maxLength hex characters."
        if (compact.length % 2 != 0) return "must contain an even number of hex characters."
        if (compact.any { it.digitToIntOrNull(16) == null }) return "must be hexadecimal."
        return null
    }

    private fun JSONObject.toDefinition() = CustomPidDefinition(
        name = getString("name"),
        mode = getString("mode"),
        pid = getString("pid"),
        unit = getString("unit"),
        minimum = optDouble("minimum", 0.0),
        maximum = optDouble("maximum", 100.0),
        byteCount = optInt("byteCount", 1),
        formula = getString("formula")
    )

    private fun CustomPidDefinition.toJson() = JSONObject()
        .put("name", name)
        .put("mode", mode)
        .put("pid", pid)
        .put("unit", unit)
        .put("minimum", minimum)
        .put("maximum", maximum)
        .put("byteCount", byteCount)
        .put("formula", formula)
}

object CustomPidFormula {
    fun evaluate(formula: String, bytes: ByteArray): Double {
        val values = mapOf(
            'A' to bytes.getOrNull(0).u(),
            'B' to bytes.getOrNull(1).u(),
            'C' to bytes.getOrNull(2).u(),
            'D' to bytes.getOrNull(3).u(),
            'E' to bytes.getOrNull(4).u(),
            'F' to bytes.getOrNull(5).u(),
            'G' to bytes.getOrNull(6).u(),
            'H' to bytes.getOrNull(7).u()
        ).filterValues { it != null }.mapValues { it.value!!.toDouble() }
        return Parser(formula.uppercase(), values).parse()
    }

    private fun Byte?.u(): Int? = this?.toInt()?.and(0xff)

    private class Parser(private val text: String, private val values: Map<Char, Double>) {
        private var index = 0

        fun parse(): Double {
            val value = expression()
            skip()
            if (index != text.length) error("Unexpected token '${text[index]}'.")
            return value
        }

        private fun expression(): Double {
            var value = term()
            while (true) {
                skip()
                value = when {
                    match('+') -> value + term()
                    match('-') -> value - term()
                    else -> return value
                }
            }
        }

        private fun term(): Double {
            var value = factor()
            while (true) {
                skip()
                value = when {
                    match('*') -> value * factor()
                    match('/') -> value / factor()
                    else -> return value
                }
            }
        }

        private fun factor(): Double {
            skip()
            if (match('+')) return factor()
            if (match('-')) return -factor()
            if (match('(')) {
                val value = expression()
                if (!match(')')) error("Missing closing parenthesis.")
                return value
            }
            val current = text.getOrNull(index) ?: error("Unexpected end of formula.")
            if (current in values) {
                index += 1
                return values.getValue(current)
            }
            return number()
        }

        private fun number(): Double {
            val start = index
            while (text.getOrNull(index)?.let { it.isDigit() || it == '.' } == true) index += 1
            if (start == index) error("Expected number or byte variable.")
            return text.substring(start, index).toDouble()
        }

        private fun match(char: Char): Boolean {
            skip()
            if (text.getOrNull(index) != char) return false
            index += 1
            return true
        }

        private fun skip() {
            while (text.getOrNull(index)?.isWhitespace() == true) index += 1
        }
    }
}

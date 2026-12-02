package dev.sigil.android.data

import android.content.Context
import dev.sigil.android.core.*
import org.json.JSONObject

data class Preferences(
    val language: String = "ru", val light: Boolean = false, val visual: VisualOptions = VisualOptions(),
    val protection: Protection = Protection.STANDARD, val compression: Compression = Compression.BALANCED,
    val sign: Boolean = false, val author: String = "", val autoScan: Boolean = true,
    val frontCamera: Boolean = false, val cameraSize: Int = 1280,
    val interval: Int = 350, val exposure: Int = 0, val diagnostics: Boolean = false,
    val haptics: Boolean = true, val secureScreen: Boolean = false
)
class Settings(context: Context) {
    private val storage = context.getSharedPreferences("sigil_settings_v1", Context.MODE_PRIVATE)
    fun load(): Preferences = runCatching { decode(JSONObject(storage.getString("settings", "{}")!!)) }.getOrDefault(Preferences())
    fun save(value: Preferences) { storage.edit().putString("settings", encode(value).toString()).apply() }
    fun profiles(): List<String> = JSONObject(storage.getString("profiles", "{}")!!).keys().asSequence().toList().sorted()
    fun saveProfile(name: String, value: Preferences) {
        checkInput(name.isNotBlank() && name.length <= 32, ErrorKind.INVALID)
        val profiles = JSONObject(storage.getString("profiles", "{}")!!)
        checkInput(profiles.length() < 20 || profiles.has(name), ErrorKind.LIMIT)
        profiles.put(name, encode(value)); storage.edit().putString("profiles", profiles.toString()).apply()
    }
    fun profile(name: String): Preferences = decode(JSONObject(storage.getString("profiles", "{}")!!).getJSONObject(name))
    fun deleteProfile(name: String) {
        val profiles = JSONObject(storage.getString("profiles", "{}")!!); profiles.remove(name)
        storage.edit().putString("profiles", profiles.toString()).apply()
    }
    companion object {
        fun visualJson(visual: VisualOptions): JSONObject = JSONObject().put("style", visual.style.ordinal).put("grid", visual.grid)
            .put("ecc", visual.correction.ordinal).put("palette", visual.palette).put("weight", visual.weight.toDouble())
            .put("decoration", visual.decoration).put("resolution", visual.resolution)
        fun parseVisual(json: JSONObject): VisualOptions = VisualOptions(
            VisualStyle.entries.getOrElse(json.optInt("style", 0)) { VisualStyle.ASTER },
            json.optInt("grid", 0).takeIf { it == 0 || it in OpticalFormat.GRIDS } ?: 0,
            Correction.entries.getOrElse(json.optInt("ecc", 1)) { Correction.ROBUST },
            json.optInt("palette", 0).coerceIn(0, 3), json.optDouble("weight", 0.76).toFloat().coerceIn(0.65f, 0.9f),
            json.optInt("decoration", 1).coerceIn(0, 2), json.optInt("resolution", 1536).takeIf { it in listOf(1024, 1536, 2048, 3072) } ?: 1536
        )
        private fun encode(value: Preferences) = JSONObject().put("visual", visualJson(value.visual))
            .put("language", value.language).put("light", value.light).put("protection", value.protection.ordinal)
            .put("compression", value.compression.ordinal).put("sign", value.sign).put("author", value.author)
            .put("autoScan", value.autoScan).put("front", value.frontCamera)
            .put("cameraSize", value.cameraSize).put("interval", value.interval).put("exposure", value.exposure)
            .put("diagnostics", value.diagnostics).put("haptics", value.haptics).put("secure", value.secureScreen)
        private fun decode(json: JSONObject) = Preferences(
            language = if (json.optString("language") == "en") "en" else "ru", light = json.optBoolean("light", false),
            visual = parseVisual(json.optJSONObject("visual") ?: JSONObject()),
            protection = Protection.entries.getOrElse(json.optInt("protection", 1)) { Protection.STANDARD },
            compression = Compression.entries.getOrElse(json.optInt("compression", 1)) { Compression.BALANCED },
            sign = json.optBoolean("sign", false), author = TextBudget.truncate(json.optString("author", ""), 48),
            autoScan = json.optBoolean("autoScan", true),
            frontCamera = json.optBoolean("front", false), cameraSize = json.optInt("cameraSize", 1280).coerceIn(640, 1920),
            interval = json.optInt("interval", 350).coerceIn(200, 1000), exposure = json.optInt("exposure", 0).coerceIn(-3, 3),
            diagnostics = json.optBoolean("diagnostics", false), haptics = json.optBoolean("haptics", true), secureScreen = json.optBoolean("secure", false)
        )
    }
}

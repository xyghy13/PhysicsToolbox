package dev.local.physicstoolbox.ui

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * UI text. Code uses English literals (`tr("Bubble Level")`, `trf("Perimeter %s %s", a, b)`), and
 * Chinese comes from assets/i18n/zh-Hans.json, which scripts/sync-strings.py builds from the iOS
 * app's Localizable.xcstrings plus i18n/android-zh-Hans.json. StringsTest fails when a literal in
 * code has no translation. Numbers and units are not translated.
 */
object I18n {
    private var table: Map<String, String> = emptyMap()
    var isChinese = false
        private set

    /** Loads the table for the activity's locale (the per-app language when one is set). */
    fun load(context: Context) {
        val locale: Locale = context.resources.configuration.locales[0]
        isChinese = locale.language == "zh"
        table = if (isChinese) read(context, "i18n/zh-Hans.json") else emptyMap()
    }

    private fun read(context: Context, path: String): Map<String, String> = try {
        val json = JSONObject(context.assets.open(path).bufferedReader().use { it.readText() })
        buildMap { json.keys().forEach { put(it, json.getString(it)) } }
    } catch (e: Exception) {
        emptyMap()
    }

    fun lookup(en: String): String = table[en] ?: en
}

/** Marks an English literal stored for later display with [tr] (tool titles, help), so StringsTest checks it. */
fun en(text: String): String = text

/** Translated UI text for an English literal. */
fun tr(en: String): String = I18n.lookup(en)

/** Translated format string; arguments are already formatted (numbers via [fixed] and friends). */
fun trf(en: String, vararg args: Any): String = String.format(I18n.lookup(en), *args)

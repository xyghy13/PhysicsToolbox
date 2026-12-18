package dev.local.physicstoolbox

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every literal passed to tr(), trf() or en() in the app's sources has a Chinese translation in
 * assets/i18n/zh-Hans.json (built by scripts/sync-strings.py), with the same number of %s.
 */
class StringsTest {
    private val sources = File("src/main/java")
    private val catalog = File("src/main/assets/i18n/zh-Hans.json")
    private val call = Regex("""\b(tr|trf|en)\(\s*"((?:[^"\\]|\\.)*)"""")

    private fun unescape(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'u' -> {
                        out.append(s.substring(i + 2, i + 6).toInt(16).toChar())
                        i += 4
                    }
                    else -> out.append(n)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun keysInCode(): Map<String, String> {
        val keys = sortedMapOf<String, String>()
        sources.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            for (m in call.findAll(file.readText())) keys.getOrPut(unescape(m.groupValues[2])) { "${file.name} ${m.groupValues[1]}" }
        }
        return keys
    }

    /** Minimal reader for the flat {"key": "value"} file the sync script writes. */
    private fun translations(): Map<String, String> {
        val text = catalog.readText()
        val entry = Regex(""""((?:[^"\\]|\\.)*)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        return entry.findAll(text).associate { unescapeJson(it.groupValues[1]) to unescapeJson(it.groupValues[2]) }
    }

    private fun unescapeJson(s: String) = unescape(s)

    @Test
    fun everyStringHasAChineseTranslation() {
        val keys = keysInCode()
        assertTrue("no strings found under ${sources.absolutePath}", keys.size > 300)
        val zh = translations()
        val missing = keys.filterKeys { it !in zh }
        assertTrue(
            "${missing.size} strings have no zh-Hans translation (add them to i18n/android-zh-Hans.json, then run scripts/sync-strings.py):\n" +
                missing.entries.joinToString("\n") { (k, where) -> "  [$where] $k" },
            missing.isEmpty(),
        )
    }

    @Test
    fun placeholdersMatch() {
        val zh = translations()
        val format = Regex("""%(\d+\$)?s""")
        val bad = keysInCode().keys.filter { key ->
            val value = zh[key] ?: return@filter false
            format.findAll(key).count() != format.findAll(value).count()
        }
        assertTrue("placeholders differ: $bad", bad.isEmpty())
    }

    @Test
    fun formatKeysHaveNoStrayPercent() {
        // trf() keys go through String.format: a lone % would throw at run time.
        val bad = Regex("""\btrf\(\s*"((?:[^"\\]|\\.)*)"""").findAll(sources.walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() })
            .map { unescape(it.groupValues[1]) }
            .filter { Regex("""%(?!(\d+\$)?s)""").containsMatchIn(it) }
            .toList()
        assertTrue("trf keys with a literal %: $bad", bad.isEmpty())
    }
}

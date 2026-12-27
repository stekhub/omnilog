package com.omnilog.app.data.db

/** Splits a SQL script into statements, respecting strings, comments and trigger bodies. */
internal fun splitSql(script: String): List<String> {
    val out = mutableListOf<String>()
    val current = StringBuilder()
    var i = 0
    fun flush() {
        val sql = current.toString().trim()
        if (sql.isNotEmpty()) out += sql
        current.clear()
    }
    while (i < script.length) {
        val c = script[i]
        when {
            script.startsWith("--", i) -> {
                i = script.indexOf('\n', i).let { if (it < 0) script.length else it }
                continue
            }
            script.startsWith("/*", i) -> {
                i = script.indexOf("*/", i + 2).let { if (it < 0) script.length else it + 2 }
                current.append(' ')
                continue
            }
            c == '\'' || c == '"' || c == '`' -> {
                // A doubled quote inside a literal simply reopens it, so no special case is needed.
                val end = script.indexOf(c, i + 1).let { if (it < 0) script.length - 1 else it }
                current.append(script, i, end + 1)
                i = end + 1
                continue
            }
            c == ';' -> {
                val isTrigger = TRIGGER.containsMatchIn(current)
                if (isTrigger && !END.containsMatchIn(current)) current.append(c) else flush()
            }
            else -> current.append(c)
        }
        i++
    }
    flush()
    return out
}

private val TRIGGER = Regex("""^\s*CREATE\s+(TEMP\s+|TEMPORARY\s+)?TRIGGER\b""", RegexOption.IGNORE_CASE)
private val END = Regex(""";\s*END\s*$""", RegexOption.IGNORE_CASE)

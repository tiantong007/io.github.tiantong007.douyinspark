package com.tiantong.spark.app.ui.common

private val INLINE_CODE_RE = Regex("`([^`]+)`")
private val BOLD_RE = Regex("\\*\\*([^*]+)\\*\\*")
private val ITALIC_RE = Regex("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])")
private val LINK_RE = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")

object Markdown {
    private const val FENCE = "```"

    private val HEADING = Regex("^#{1,6}\\s+.*$")
    private val BULLET = Regex("^[-*]\\s+.*$")
    private val ORDERED = Regex("^\\d+\\.\\s+.*$")

    private val ESCAPES = mapOf('&' to "&amp;", '<' to "&lt;", '>' to "&gt;", '"' to "&quot;")

    fun toHtml(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val html = StringBuilder()
        val paragraph = Paragraph()
        var i = 0
        while (i < lines.size) {
            val text = lines[i].trim()
            i = when {
                text.startsWith(FENCE) -> {
                    paragraph.flush(html)
                    fence(lines, i, html)
                }

                text.startsWith("|") && separatorLine(lines.getOrElse(i + 1) { "" }) -> {
                    paragraph.flush(html)
                    table(lines, i, html)
                }

                HEADING.matches(text) -> {
                    paragraph.flush(html)
                    heading(text, html)
                    i + 1
                }

                text == "---" || text == "***" -> {
                    paragraph.flush(html)
                    html.append("<hr>\n")
                    i + 1
                }

                text.startsWith(">") -> {
                    paragraph.flush(html)
                    quote(lines, i, html)
                }

                BULLET.matches(text) -> {
                    paragraph.flush(html)
                    list(lines, i, html, BULLET, true)
                }

                ORDERED.matches(text) -> {
                    paragraph.flush(html)
                    list(lines, i, html, ORDERED, false)
                }

                text.isEmpty() -> {
                    paragraph.flush(html)
                    i + 1
                }

                else -> {
                    paragraph.add(text)
                    i + 1
                }
            }
        }
        paragraph.flush(html)
        return html.toString()
    }

    private fun fence(lines: List<String>, start: Int, html: StringBuilder): Int {
        val language = lines[start].trim().removePrefix(FENCE).trim()
        val body = StringBuilder()
        var i = start + 1
        while (i < lines.size && !lines[i].trim().startsWith(FENCE)) {
            body.append(lines[i]).append('\n')
            i++
        }
        html.append("<pre><code")
        if (language.isNotEmpty()) html.append(" class=\"language-").append(escape(language)).append('"')
        html.append('>').append(escape(body.toString())).append("</code></pre>\n")
        return if (i < lines.size) i + 1 else i
    }

    private fun table(lines: List<String>, start: Int, html: StringBuilder): Int {
        val header = cells(lines[start].trim())
        val rows = ArrayList<List<String>>()
        var i = start + 2
        while (i < lines.size && lines[i].trim().startsWith("|")) {
            rows.add(cells(lines[i].trim()))
            i++
        }
        html.append("<table><thead><tr>")
        header.forEach { html.append("<th>").append(inline(it)).append("</th>") }
        html.append("</tr></thead><tbody>")
        rows.forEach { row ->
            html.append("<tr>")
            row.forEach { html.append("<td>").append(inline(it)).append("</td>") }
            html.append("</tr>")
        }
        html.append("</tbody></table>\n")
        return i
    }

    private fun heading(text: String, html: StringBuilder) {
        val level = text.takeWhile { it == '#' }.length
        html.append("<h").append(level).append('>')
            .append(inline(text.drop(level).trim()))
            .append("</h").append(level).append(">\n")
    }

    private fun quote(lines: List<String>, start: Int, html: StringBuilder): Int {
        val parts = ArrayList<String>()
        var i = start
        while (i < lines.size && lines[i].trim().startsWith(">")) {
            parts.add(lines[i].trim().removePrefix(">").trim())
            i++
        }
        html.append("<blockquote>").append(inline(parts.joinToString(" "))).append("</blockquote>\n")
        return i
    }

    private fun list(lines: List<String>, start: Int, html: StringBuilder, pattern: Regex, unordered: Boolean): Int {
        html.append(if (unordered) "<ul>" else "<ol>")
        var i = start
        while (i < lines.size && pattern.matches(lines[i].trim())) {
            val text = lines[i].trim()
            val item = if (unordered) text.drop(2).trim() else text.substringAfter('.').trim()
            html.append("<li>").append(inline(item)).append("</li>")
            i++
        }
        html.append(if (unordered) "</ul>\n" else "</ol>\n")
        return i
    }

    private fun separatorLine(line: String): Boolean {
        val text = line.trim()
        if (!text.startsWith("|")) return false
        return cells(text).all { cell -> cell.isNotEmpty() && cell.all { c -> c == '-' || c == ':' } }
    }

    private fun cells(row: String): List<String> = row.trim().trim('|').split('|').map { it.trim() }

    private fun escape(text: String): String =
        buildString(text.length) {
            text.forEach { ch -> append(ESCAPES[ch] ?: ch.toString()) }
        }

    private fun inline(text: String): String {
        val stash = ArrayList<String>()
        var body =
            INLINE_CODE_RE.replace(text) { match ->
                stash.add(match.groupValues[1])
                "\u0000${stash.size - 1}\u0000"
            }
        body = escape(body)
        body = BOLD_RE.replace(body) { "<strong>${it.groupValues[1]}</strong>" }
        body = ITALIC_RE.replace(body) { "<em>${it.groupValues[1]}</em>" }
        body = LINK_RE.replace(body) { "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>" }
        stash.forEachIndexed { position, code ->
            body = body.replace("\u0000$position\u0000", "<code>" + escape(code) + "</code>")
        }
        return body
    }

    private class Paragraph {
        private val lines = ArrayList<String>()

        fun add(line: String) {
            lines.add(line)
        }

        fun flush(html: StringBuilder) {
            if (lines.isEmpty()) return
            html.append("<p>").append(Markdown.inline(lines.joinToString(" "))).append("</p>\n")
            lines.clear()
        }
    }
}

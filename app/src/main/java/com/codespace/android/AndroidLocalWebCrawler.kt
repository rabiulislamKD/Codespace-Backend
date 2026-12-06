package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque

/** Bounded public-web crawler for explicit Local tasks; no cookies, credentials, or private-network access. */
internal object AndroidLocalWebCrawler {
    private const val MAX_BODY = 1_500_000
    private const val MAX_PAGES_HARD = 20
    private data class Link(val url: String, val text: String)
    private data class Page(val url: String, val status: Int, val title: String, val text: String, val links: List<Link>)
    private data class RobotsRule(val allow: Boolean, val pattern: String)
    private data class RobotsPolicy(val rules: List<RobotsRule>, val delayMs: Long) {
        fun allows(url: URL): Boolean {
            val target = url.path + (url.query?.let { "?$it" } ?: "")
            val matches = rules.filter { rule ->
                val p = rule.pattern
                if (p.isBlank()) false else {
                    val anchored = p.endsWith("$")
                    val raw = p.removeSuffix("$")
                    val regex = Regex("^" + raw.split('*').joinToString(".*") { Regex.escape(it) } + (if (anchored) "$" else ".*"))
                    regex.matches(target)
                }
            }
            val best = matches.maxWithOrNull(compareBy<RobotsRule> { it.pattern.length }.thenBy { if (it.allow) 1 else 0 }) ?: return true
            return best.allow
        }
    }

    private fun safeUrl(raw: String): URL {
        val u = URL(raw)
        require(u.protocol.equals("https", true) && u.host.isNotBlank() && u.userInfo == null && (u.port == -1 || u.port == 443)) { "Crawler only accepts public HTTPS URLs" }
        AndroidNetworkGuard.requirePublicHost(u.host)
        return u
    }
    private fun download(start: URL): Pair<URL, Pair<Int, String>> {
        var target = start
        repeat(5) {
            safeUrl(target.toExternalForm())
            val c = target.openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 15000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "CodeSpace-Android-Crawler/3.18.4 (+respectful-public-page-fetch)")
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.8")
            c.setRequestProperty("Accept-Encoding", "identity")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val location = c.getHeaderField("Location") ?: throw IllegalStateException("Redirect omitted Location")
                    target = URL(target, location); safeUrl(target.toExternalForm()); return@repeat
                }
                if (code !in 200..299) return target to (code to "")
                val type = c.contentType.orEmpty().lowercase()
                if (!(type.contains("html") || type.contains("text/plain") || type.isBlank())) return target to (code to "")
                require(c.contentLengthLong == -1L || c.contentLengthLong <= MAX_BODY) { "Page exceeds 1.5 MB" }
                val bytes = c.inputStream.use { input -> val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); var n: Int; while (input.read(b).also { n = it } > 0) { require(out.size() + n <= MAX_BODY) { "Page exceeds 1.5 MB" }; out.write(b, 0, n) }; out.toByteArray() }
                return target to (code to String(bytes, StandardCharsets.UTF_8))
            } finally { c.disconnect() }
        }
        throw IllegalStateException("Too many redirects")
    }
    private fun unescape(s: String): String = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
    private fun parse(url: URL, code: Int, html: String): Page {
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { unescape(it.replace(Regex("<[^>]+>"), " ").trim()) }.orEmpty().take(300)
        val clean = html.replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?is)<!--.*?-->"), " ")
        val links = mutableListOf<Link>()
        Regex("(?is)<a\\b([^>]*?)href\\s*=\\s*['\"]([^'\"]+)['\"]([^>]*)>(.*?)</a>").findAll(clean).take(300).forEach { m ->
            val raw = unescape(m.groupValues[2].trim()); val label = unescape(m.groupValues[4].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()).take(160)
            if (raw.isNotBlank() && !raw.startsWith("#") && !raw.startsWith("javascript:", true) && !raw.startsWith("mailto:", true)) runCatching { val resolved = URL(url, raw); if (resolved.protocol.equals("https", true)) links.add(Link(resolved.toExternalForm(), label)) }
        }
        val text = unescape(clean.replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>|</h[1-6]>|</tr>"), "\n")
            .replace(Regex("<[^>]+>"), " ").replace(Regex("[\\t\\x0B\\f\\r ]+"), " ").replace(Regex("\\n[ ]+"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()).take(60_000)
        return Page(url.toExternalForm(), code, title, text, links)
    }
    private fun robotsPolicy(url: URL): RobotsPolicy {
        val robots = URL(url, "/robots.txt")
        val (_, response) = try { download(robots) } catch (e: Exception) {
            throw IllegalStateException("Could not verify robots.txt; crawl stopped to avoid ignoring the site's crawl policy: ${e.message}")
        }
        val status = response.first
        if (status == 404 || status == 410) return RobotsPolicy(emptyList(), 350)
        if (status == 401 || status == 403) return RobotsPolicy(listOf(RobotsRule(false, "/")), 1000)
        require(status in 200..299) { "robots.txt returned HTTP $status; crawl stopped" }
        val text = response.second
        var agents = mutableListOf<String>()
        var directivesSeen = false
        val groups = mutableListOf<Pair<List<String>, List<Pair<String, String>>>>()
        var directives = mutableListOf<Pair<String, String>>()
        text.lineSequence().take(5000).forEach { raw ->
            val line = raw.substringBefore('#').trim()
            val colon = line.indexOf(':')
            if (colon <= 0) return@forEach
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (key == "user-agent") {
                if (directivesSeen && agents.isNotEmpty()) {
                    groups.add(agents.toList() to directives.toList())
                    agents = mutableListOf(); directives = mutableListOf(); directivesSeen = false
                }
                if (value.isNotBlank()) agents.add(value.lowercase())
            } else if (agents.isNotEmpty()) {
                if (key in setOf("allow", "disallow", "crawl-delay")) directives.add(key to value)
                directivesSeen = true
            }
        }
        if (agents.isNotEmpty()) groups.add(agents.toList() to directives.toList())
        val matching = groups.filter { (ua, _) -> ua.any { it == "*" || it.contains("codespace-android-crawler") } }
        val rules = mutableListOf<RobotsRule>()
        var delay = 350L
        matching.forEach { (_, rows) -> rows.forEach { (key, value) ->
            when (key) {
                "allow" -> if (value.isNotBlank()) rules.add(RobotsRule(true, value))
                "disallow" -> if (value.isNotBlank()) rules.add(RobotsRule(false, value))
                "crawl-delay" -> value.toDoubleOrNull()?.let { delay = maxOf(delay, (it * 1000).toLong().coerceIn(0, 10_000)) }
            }
        } }
        return RobotsPolicy(rules, delay.coerceIn(350, 10_000))
    }
    fun crawl(startRaw: String, maxPagesRaw: Int, depthRaw: Int, sameHost: Boolean = true, cancelled: () -> Boolean = { false }): JSONObject {
        val start = safeUrl(startRaw.trim()); val maxPages = maxPagesRaw.coerceIn(1, MAX_PAGES_HARD); val maxDepth = depthRaw.coerceIn(0, 2)
        val policies = HashMap<String, RobotsPolicy>()
        fun policyFor(url: URL): RobotsPolicy = policies.getOrPut(url.protocol + "://" + url.host + (if (url.port == -1 || url.port == 443) "" else ":${url.port}")) { robotsPolicy(url) }
        require(policyFor(start).allows(start)) { "robots.txt disallows crawling this URL" }
        val queue = ArrayDeque<Pair<URL, Int>>(); queue.add(start to 0)
        val visited = linkedSetOf<String>(); val pages = JSONArray(); val errors = JSONArray(); var totalChars = 0
        var nextRequestAt = System.currentTimeMillis()
        while (queue.isNotEmpty() && visited.size < maxPages && totalChars < 600_000) {
            if (cancelled()) throw java.util.concurrent.CancellationException("Web crawl cancelled")
            val (url, depth) = queue.removeFirst(); val normalized = url.toExternalForm().substringBefore('#')
            if (!visited.add(normalized)) continue
            try {
                val policy = policyFor(url)
                if (!policy.allows(url)) { errors.put(JSONObject().put("url", normalized).put("error", "Blocked by robots.txt")); continue }
                val waitMs = (nextRequestAt - System.currentTimeMillis()).coerceAtLeast(0)
                if (waitMs > 0) Thread.sleep(waitMs)
                if (cancelled()) throw java.util.concurrent.CancellationException("Web crawl cancelled")
                val (finalUrl, response) = download(url)
                val page = parse(finalUrl, response.first, response.second)
                totalChars += page.text.length
                val row = JSONObject().put("url", page.url).put("status", page.status).put("title", page.title).put("text", page.text)
                    .put("depth", depth).put("links", JSONArray().also { a -> page.links.take(80).forEach { a.put(JSONObject().put("url", it.url).put("text", it.text)) } })
                pages.put(row)
                if (depth < maxDepth && page.status in 200..299) {
                    page.links.forEach { link ->
                        if (queue.size < 200 && (!sameHost || URL(link.url).host.equals(start.host, true)) && link.url !in visited) runCatching { queue.add(safeUrl(link.url) to depth + 1) }
                    }
                }
                nextRequestAt = System.currentTimeMillis() + policy.delayMs
            } catch (e: Exception) {
                if (e is java.util.concurrent.CancellationException) throw e
                errors.put(JSONObject().put("url", normalized).put("error", (e.message ?: "Fetch failed").take(300)))
            }
        }
        return JSONObject().put("startUrl", start.toExternalForm()).put("pages", pages).put("pageCount", pages.length()).put("errors", errors)
            .put("truncated", queue.isNotEmpty() || totalChars >= 600_000).put("characters", totalChars).put("sameHostOnly", sameHost)
    }
}

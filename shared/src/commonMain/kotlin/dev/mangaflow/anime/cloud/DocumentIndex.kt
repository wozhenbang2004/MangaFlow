package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.animeCatalogueNames
import dev.mangaflow.anime.animeWorkDisplayKeys
import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

private const val storageKey = "anime.documents.v1"
private const val maxEntries = 5000
private val aliasSeparator = Regex("""\s*[/／|｜]\s*""")

/** A document contains leads for many works, never an automatic episode binding. */
internal class DocumentSource(val url: String, val title: String = "金山文档", val links: List<ShareHint> = emptyList()) {
    // WPS mounts only part of a long document. A missing row during a scroll is not a deletion.
    fun append(incoming: List<ShareHint>, name: String = title): DocumentSource {
        if (incoming.isEmpty()) return this
        val rows = links.associateByTo(linkedMapOf<Pair<String, String>, ShareHint>()) { it.url to it.label }
        var changed = name != title
        for (link in incoming) {
            val key = link.url to link.label
            val old = rows[key]
            if (old == null) {
                require(rows.size < maxEntries) { "文档条目已满，请移除后重新收录需要的章节" }
                rows[key] = link
            } else {
                val type = link.type.takeUnless { it == "金山文档" } ?: old.type
                val code = link.code.ifBlank { old.code }
                if (old.type == type && old.code == code) continue
                rows[key] = ShareHint(type, link.label, link.url, code)
            }
            changed = true
        }
        return if (changed) DocumentSource(url, name, rows.values.toList()) else this
    }

    // The web page is untrusted even when the page itself has a valid KDocs address.
    fun capture(raw: String): DocumentSource {
        require(raw.length <= 2_000_000)
        val snapshot = Json.parseToJsonElement(raw).jsonObject
        val name = snapshot["title"]?.jsonPrimitive?.contentOrNull?.trim()?.take(100).orEmpty()
        val incoming = snapshot.getValue("links").jsonArray.take(DOCUMENT_LINK_LIMIT).mapNotNull { row ->
            val fields = row as? JsonArray ?: return@mapNotNull null
            if (fields.size != 4 || fields.any { it !is JsonPrimitive || !it.isString }) return@mapNotNull null
            val (label, address, section, code) = fields.map { it.jsonPrimitive.content.trim() }
            if (!isDocumentShare(address) || code.length > 128) return@mapNotNull null
            ShareHint(section.take(46).ifBlank { "金山文档" }, label.take(180), address, code)
        }
        return append(incoming, name.ifBlank { title })
    }

    fun filtered(query: String): List<ShareHint> {
        if (query.isBlank()) return links
        val key = animeWorkTitleKey(query)
        val hostFilter = query.trim().takeIf { '.' in it }
        return links.filter { link ->
            (key.isNotEmpty() && (key in animeWorkTitleKey(link.label) || key in animeWorkTitleKey(link.type))) ||
                (hostFilter != null && link.host.contains(hostFilter, ignoreCase = true))
        }
    }

    fun encode() = buildJsonArray {
        add(url)
        add(title)
        add(buildJsonArray {
            links.forEach { link -> add(buildJsonArray {
                add(link.type); add(link.label); add(link.url); add(link.code)
            }) }
        })
    }

    companion object {
        fun decode(value: JsonElement): DocumentSource {
            val data = value.jsonArray
            val url = data[0].jsonPrimitive.content
            require(isDocumentPage(url))
            val links = data[2].jsonArray.mapNotNull { entry ->
                val (section, label, address, code) = entry.jsonArray.map { it.jsonPrimitive.content }
                if (isDocumentShare(address)) ShareHint(section, label, address, code) else null
            }
            return DocumentSource(url, data[1].jsonPrimitive.content, links)
        }
    }
}

internal class DocumentCatalog(val sources: List<DocumentSource> = emptyList(), val unavailable: Boolean = false) {
    private val titles by lazy {
        sources.flatMap { source ->
            source.links.map { row ->
                val names = listOf(row.label) + row.label.split(aliasSeparator, limit = 10)
                row to names.distinct().flatMap(::animeWorkDisplayKeys).toSet()
            }
        }
    }

    fun forSubject(subject: AnimeSubject): List<ShareHint> {
        if (sources.isEmpty()) return emptyList()
        val keys = animeCatalogueNames(subject).flatMap(::animeWorkDisplayKeys).toSet()
        val candidates = keys.filter { it.length >= 3 && !it.startsWith("season:") }
        val exact = mutableListOf<ShareHint>()
        val related = mutableListOf<ShareHint>()
        for ((row, names) in titles) {
            if (names.any { it in keys }) exact.add(row)
            else if (names.any { name -> !name.startsWith("season:") && candidates.any { it in name } }) related.add(row)
        }
        return (exact + related).distinctBy { it.url }.take(80)
    }
}

/** Local only. Never forward document URLs, contents or codes to the external search service. */
internal class DocumentIndex(private val context: PlatformContext, scope: CoroutineScope) {
    private val mutex = Mutex()
    private val state = MutableStateFlow(DocumentCatalog())
    val catalog = state.asStateFlow()
    private val restore = scope.launch(Dispatchers.IO) {
        try {
            val raw = readSecret(context, storageKey) ?: return@launch
            state.value = DocumentCatalog(Json.parseToJsonElement(raw).jsonArray.map { DocumentSource.decode(it) })
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { state.value = DocumentCatalog(unavailable = true) }
    }

    suspend fun save(source: DocumentSource, remove: Boolean = false, existingOnly: Boolean = false) =
        withContext(Dispatchers.IO) {
            restore.join()
            mutex.withLock {
                check(!state.value.unavailable) { "无法读取文档索引，请解锁系统凭据后重启漫流" }
                require(isDocumentPage(source.url)) { "请填写有效的金山文档分享地址" }
                val all = state.value.sources.toMutableList()
                val index = all.indexOfFirst { it.url == source.url }
                when {
                    index < 0 && (remove || existingOnly) -> return@withLock
                    remove -> all.removeAt(index)
                    index < 0 -> all.add(0, source)
                    else -> {
                        val old = all[index]
                        val updated = old.append(source.links, source.title)
                        if (old === updated) return@withLock
                        all[index] = updated
                    }
                }
                if (all.isEmpty()) deleteSecret(context, storageKey)
                else {
                    val json = buildJsonArray { all.forEach { add(it.encode()) } }.toString()
                    // Leave room for the Windows protected value and its Base64 envelope.
                    require(json.encodeToByteArray().size <= 700 * 1024) { "文档索引已满，请先移除不再使用的文档" }
                    writeSecret(context, storageKey, json)
                }
                state.value = DocumentCatalog(all)
            }
        }
}

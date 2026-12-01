package com.muthukumar.echo.learn

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The fixed error-tag list in `shared/taxonomy.json`, shared with the MCP server and the Mac app. */
object Taxonomy {
    @Serializable data class Example(val wrong: String, val right: String)
    @Serializable data class Tag(val id: String, val name: String, val definition: String, val examples: List<Example> = emptyList())
    @Serializable private data class File(val version: Int, val tags: List<Tag>)

    val tags: List<Tag> by lazy {
        val text = Taxonomy::class.java.getResourceAsStream("/taxonomy.json")!!.use { it.readBytes().decodeToString() }
        Json { ignoreUnknownKeys = true }.decodeFromString<File>(text).tags
    }

    private val byId by lazy { tags.associateBy { it.id } }
    fun get(id: String): Tag? = byId[id]
    fun name(id: String): String = byId[id]?.name ?: id
}

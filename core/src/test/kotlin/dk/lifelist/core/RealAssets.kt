package dk.lifelist.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The files the app ships, read as the app reads them. */
internal object RealAssets {

    private fun json(name: String): JsonElement {
        var dir = File(".").absoluteFile
        while (!File(dir, "shared/model/$name").exists()) dir = dir.parentFile
        return Json.parseToJsonElement(File(dir, "shared/model/$name").readText())
    }

    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.number() = this?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull

    val names: OtherNames by lazy {
        val file = json("names.json").jsonObject
        fun many(key: String) = file.getValue(key).jsonObject.entries.associate { (id, list) ->
            id.toInt() to list.jsonArray.map { it.jsonPrimitive.content }
        }
        OtherNames(
            english = file.getValue("en").jsonObject.entries.associate { (id, n) ->
                id.toInt() to n.jsonPrimitive.content
            },
            danish = many("da"),
            also = many("also"),
        )
    }

    val checklist: Checklist by lazy {
        val file = json("checklist.json").jsonObject
        Checklist(
            families = file.getValue("families").jsonObject.entries.associate { (id, f) ->
                val o = f.jsonObject
                id.toInt() to ChecklistFamily(
                    id.toInt(), o["name"].text()!!, names.english[id.toInt()] ?: o["vernacular_en"].text(),
                    o.getValue("lineage").jsonArray.map { it.jsonPrimitive.int },
                    o["species"].number()!!, o["model"].number()!!,
                )
            },
            species = file.getValue("species").jsonObject.entries.associate { (id, s) ->
                val o = s.jsonObject
                id.toInt() to ChecklistSpecies(
                    id.toInt(), o["name"].text()!!, names.english[id.toInt()] ?: o["vernacular_en"].text(),
                    o["family"].number(), o["records"].number()!!,
                    o["model"]!!.jsonPrimitive.booleanOrNull == true,
                )
            },
        )
    }

    fun taxonomy(name: String) = Taxonomy(
        json(name).jsonArray.map {
            val o = it.jsonObject
            Taxon(
                taxonId = o["taxon_id"].number()!!, parentId = o["parent_id"].number(),
                rank = o["rank"].text()!!, scientificName = o["scientific_name"].text()!!,
                vernacularEn = o["vernacular_en"].text(), leafIndex = o["leaf_index"].number(),
            )
        }
    )

    /** The tree the app looks names up in. */
    val everything: Taxonomy by lazy {
        Names.merge(listOf(taxonomy("taxonomy.json"), taxonomy("audio_taxonomy.json")), checklist)
            .renamed(names.english)
    }

    val finder by lazy { Finder(everything, checklist, names) }
    val tree by lazy { Tree(checklist) }

    val clues: Clues by lazy {
        val file = json("clues.json").jsonObject
        fun sizes(key: String) = file.getValue(key).jsonObject.entries
            .associate { (id, v) -> id.toInt() to v.jsonPrimitive.content.toFloat() }
        fun JsonElement.words() = jsonArray.map { it.jsonPrimitive.content }.toSet()
        Clues(
            outlines = json("outlines.json").jsonArray.map {
                val o = it.jsonObject
                Outline(
                    o["key"].text()!!, o["group"].text()!!, o["heading"].text()!!, o["label"].text()!!,
                    o["hint"].text()!!, o.getValue("fits").words(), o.getValue("mistaken").words(),
                )
            },
            months = file.getValue("months").jsonObject.entries.associate { (id, v) ->
                id.toInt() to v.jsonArray.map { it.jsonPrimitive.int }.toIntArray()
            },
            millimetres = sizes("mm"), grams = sizes("grams"),
        )
    }
}

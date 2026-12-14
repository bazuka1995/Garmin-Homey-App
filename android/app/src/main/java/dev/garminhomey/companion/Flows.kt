package dev.garminhomey.companion

import org.json.JSONObject

/** A Homey Flow that can be started from the app. [folder] is "" when it isn't in a folder. */
data class HomeyFlow(
    val id: String,
    val name: String,
    val folder: String,
    val advanced: Boolean,
)

/** The same Flow: IDs of normal and Advanced Flows are separate. */
fun StarredFlow.matches(flow: HomeyFlow): Boolean = id == flow.id && advanced == flow.advanced

/**
 * After Flows load: drops starred Flows that were deleted, and picks up new
 * names. A Flow that is only turned off stays starred. A kind that didn't load
 * (Advanced Flows on an older Homey) is left alone.
 */
fun pruneStarredFlows(starred: List<StarredFlow>, loaded: LoadedFlows): List<StarredFlow> =
    starred.mapNotNull { star ->
        val kindLoaded = if (star.advanced) loaded.advancedLoaded else loaded.normalLoaded
        if (!kindLoaded) return@mapNotNull star
        loaded.existing[star.id to star.advanced]?.let { star.copy(name = it) }
    }

/** Every Flow in a Flow list from Homey, on or off, as (id, advanced) to its name. */
fun existingFlows(all: JSONObject, advanced: Boolean): Map<Pair<String, Boolean>, String> =
    all.keys().asSequence().mapNotNull { key ->
        val flow = all.optJSONObject(key) ?: return@mapNotNull null
        (flow.optString("id").ifBlank { key } to advanced) to flow.optString("name").ifBlank { "Flow" }
    }.toMap()

/**
 * Keeps the Flows that can be started: enabled, and starting with "This Flow
 * is started" (Homey calls that triggerable). Sorted by folder name, Flows
 * without a folder last, then by name.
 */
fun parseFlows(flows: JSONObject, advanced: JSONObject, folders: JSONObject): List<HomeyFlow> {
    val folderNames = folders.keys().asSequence()
        .associateWith { folders.optJSONObject(it)?.optString("name").orEmpty() }

    fun read(all: JSONObject, isAdvanced: Boolean): List<HomeyFlow> =
        all.keys().asSequence().mapNotNull { key ->
            val flow = all.optJSONObject(key) ?: return@mapNotNull null
            if (!flow.optBoolean("enabled", true) || !flow.optBoolean("triggerable", false)) return@mapNotNull null
            val folderId = flow.opt("folder").takeUnless { it == JSONObject.NULL }?.toString()
            HomeyFlow(
                id = flow.optString("id").ifBlank { key },
                name = flow.optString("name").ifBlank { "Flow" },
                folder = folderId?.let { folderNames[it] }.orEmpty(),
                advanced = isAdvanced,
            )
        }.toList()

    return (read(flows, false) + read(advanced, true))
        .sortedWith(compareBy({ it.folder.isEmpty() }, { it.folder.lowercase() }, { it.name.lowercase() }))
}

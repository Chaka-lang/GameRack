package com.gamerack.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LibraryStore(context: Context) {

    private val prefs = context.getSharedPreferences("gamerack", Context.MODE_PRIVATE)

    fun loadGames(): MutableList<Game> {
        val result = mutableListOf<Game>()
        val raw = prefs.getString("library", "[]") ?: "[]"
        val array = JSONArray(raw)

        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val typeStr = item.optString("entryType", EntryType.APP.name)
            val entryType = EntryType.entries.firstOrNull { it.name == typeStr } ?: EntryType.APP
            val pkg = item.optString("package", "")
            val romUri = item.optString("romUri", "")
            val defaultId = if (entryType == EntryType.ROM) "rom:$romUri" else "app:$pkg"
            val id = item.optString("id", defaultId).ifBlank { defaultId }

            result.add(
                Game(
                    id = id,
                    entryType = entryType,
                    packageId = pkg,
                    title = item.getString("title"),
                    description = item.optString("description", ""),
                    favorite = item.optBoolean("favorite", false),
                    platform = normalizePlatform(item.optString("platform", "Android")),
                    romUri = romUri,
                    emulatorPackage = item.optString("emulatorPackage", "")
                )
            )
        }
        return result
    }

    fun saveGames(games: List<Game>) {
        val array = JSONArray()
        games.forEach { game ->
            array.put(
                JSONObject().apply {
                    put("id", game.id)
                    put("entryType", game.entryType.name)
                    put("package", game.packageId)
                    put("title", game.title)
                    put("description", game.description)
                    put("favorite", game.favorite)
                    put("platform", normalizePlatform(game.platform))
                    put("romUri", game.romUri)
                    put("emulatorPackage", game.emulatorPackage)
                }
            )
        }
        prefs.edit().putString("library", array.toString()).apply()
    }

    fun loadFolders(): MutableList<PlatformFolder> {
        val result = mutableListOf<PlatformFolder>()
        val raw = prefs.getString("rom_folders", "[]") ?: "[]"
        val array = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return result
        }

        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val uri = item.optString("treeUri", "")
            if (uri.isBlank()) continue
            result.add(
                PlatformFolder(
                    platform = normalizePlatform(item.optString("platform", "PSP")),
                    treeUri = uri,
                    emulatorPackage = item.optString("emulatorPackage", "")
                )
            )
        }
        return result
    }

    fun saveFolders(folders: List<PlatformFolder>) {
        val array = JSONArray()
        folders.forEach { folder ->
            array.put(
                JSONObject().apply {
                    put("platform", normalizePlatform(folder.platform))
                    put("treeUri", folder.treeUri)
                    put("emulatorPackage", folder.emulatorPackage)
                }
            )
        }
        prefs.edit().putString("rom_folders", array.toString()).apply()
    }

    fun loadSortMode(): SortMode {
        val saved = prefs.getString("sort_mode", SortMode.NAME_ASC.name)
        return SortMode.entries.firstOrNull { it.name == saved } ?: SortMode.NAME_ASC
    }

    fun saveSortMode(mode: SortMode) {
        prefs.edit().putString("sort_mode", mode.name).apply()
    }

    fun loadGridColumns(): Int {
        return prefs.getInt("grid_columns", 3).coerceIn(2, 4)
    }

    fun saveGridColumns(columns: Int) {
        prefs.edit().putInt("grid_columns", columns.coerceIn(2, 4)).apply()
    }
}

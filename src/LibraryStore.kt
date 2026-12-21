package com.gamerack.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LibraryStore(context: Context) {

    private companion object {
        const val PREFS_NAME = "gamerack_library"
        const val KEY_GAMES = "games_json"
        const val KEY_FOLDERS = "folders_json"
        const val KEY_SORT_MODE = "sort_mode"
        const val KEY_GRID_COLUMNS = "grid_columns"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadGames(): List<Game> {
        val raw = prefs.getString(KEY_GAMES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()

        val array = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return emptyList()
        }

        val result = mutableListOf<Game>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            if (id.isEmpty()) continue

            val typeRaw = item.optString("entryType", EntryType.APP.name)
            val entryType = try {
                EntryType.valueOf(typeRaw)
            } catch (_: IllegalArgumentException) {
                EntryType.APP
            }

            result.add(
                Game(
                    id = id,
                    entryType = entryType,
                    packageId = item.optString("packageId", ""),
                    title = item.optString("title", "Untitled"),
                    platform = normalizePlatform(item.optString("platform", "Android")),
                    description = item.optString("description", ""),
                    favorite = item.optBoolean("favorite", false),
                    romUri = item.optString("romUri", ""),
                    emulatorPackage = item.optString("emulatorPackage", ""),
                    coverPath = item.optString("coverPath", "")
                )
            )
        }
        return result
    }

    fun saveGames(games: List<Game>) {
        val array = JSONArray()
        games.forEach { game ->
            val obj = JSONObject().apply {
                put("id", game.id)
                put("entryType", game.entryType.name)
                put("packageId", game.packageId)
                put("title", game.title)
                put("platform", normalizePlatform(game.platform))
                put("description", game.description)
                put("favorite", game.favorite)
                put("romUri", game.romUri)
                put("emulatorPackage", game.emulatorPackage)
                put("coverPath", game.coverPath)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_GAMES, array.toString()).apply()
    }

    fun loadFolders(): List<PlatformFolder> {
        val raw = prefs.getString(KEY_FOLDERS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()

        val array = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return emptyList()
        }

        val result = mutableListOf<PlatformFolder>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val treeUri = item.optString("treeUri", "").trim()
            if (treeUri.isEmpty()) continue

            result.add(
                PlatformFolder(
                    platform = normalizePlatform(item.optString("platform", "PSP")),
                    treeUri = treeUri,
                    emulatorPackage = item.optString("emulatorPackage", "")
                )
            )
        }
        return result
    }

    fun saveFolders(folders: List<PlatformFolder>) {
        val array = JSONArray()
        folders.forEach { folder ->
            val obj = JSONObject().apply {
                put("platform", normalizePlatform(folder.platform))
                put("treeUri", folder.treeUri)
                put("emulatorPackage", folder.emulatorPackage)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_FOLDERS, array.toString()).apply()
    }

    fun loadSortMode(): SortMode {
        val rawId = prefs.getInt(KEY_SORT_MODE, SortMode.NAME_ASC.id)
        return SortMode.entries.firstOrNull { it.id == rawId } ?: SortMode.NAME_ASC
    }

    fun saveSortMode(mode: SortMode) {
        prefs.edit().putInt(KEY_SORT_MODE, mode.id).apply()
    }

    fun loadGridColumns(): Int {
        return prefs.getInt(KEY_GRID_COLUMNS, 3).coerceIn(2, 4)
    }

    fun saveGridColumns(columns: Int) {
        prefs.edit().putInt(KEY_GRID_COLUMNS, columns.coerceIn(2, 4)).apply()
    }
}

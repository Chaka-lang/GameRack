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
        const val KEY_WALLPAPER = "wallpaper_path"
        const val KEY_DETAILS_STYLE = "details_style"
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
            gameFromJson(item)?.let { result.add(it) }
        }
        return result
    }

    fun saveGames(games: List<Game>) {
        val array = JSONArray()
        games.forEach { game -> array.put(gameToJson(game)) }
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
            folderFromJson(item)?.let { result.add(it) }
        }
        return result
    }

    fun saveFolders(folders: List<PlatformFolder>) {
        val array = JSONArray()
        folders.forEach { folder -> array.put(folderToJson(folder)) }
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

    fun loadWallpaper(): String {
        return prefs.getString(KEY_WALLPAPER, "") ?: ""
    }

    fun saveWallpaper(path: String) {
        prefs.edit().putString(KEY_WALLPAPER, path).apply()
    }

    fun clearWallpaper() {
        prefs.edit().remove(KEY_WALLPAPER).apply()
    }

    fun loadDetailsStyle(): Int {
        return prefs.getInt(KEY_DETAILS_STYLE, DETAILS_STYLE_DEFAULT).coerceIn(0, 2)
    }

    fun saveDetailsStyle(style: Int) {
        prefs.edit().putInt(KEY_DETAILS_STYLE, style.coerceIn(0, 2)).apply()
    }
}

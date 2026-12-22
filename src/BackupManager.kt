package com.gamerack.launcher

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Creates and restores full GameRack backups.
 *
 * A backup is a plain .zip file that contains:
 *  - gamerack_backup.json : the manifest with games, folders and app settings
 *  - covers/<file>.jpg    : every custom cover artwork referenced by the games
 *
 * The manifest is guarded by a "formatVersion" field, so newer backups are
 * rejected cleanly on older builds instead of loading broken data.
 */
object BackupManager {

    const val BACKUP_FORMAT_VERSION = 1
    const val MIME_TYPE = "application/zip"

    private const val MANIFEST_ENTRY = "gamerack_backup.json"
    private const val COVER_ENTRY_PREFIX = "covers/"
    private const val BACKGROUND_ENTRY_PREFIX = "backgrounds/"
    private const val MANIFEST_APP_ID = "GameRack"

    data class BackupStats(
        val gameCount: Int,
        val folderCount: Int,
        val coverCount: Int,
        val backgroundCount: Int
    )

    data class RestoredBackup(
        val games: List<Game>,
        val folders: List<PlatformFolder>,
        val sortMode: SortMode,
        val gridColumns: Int,
        val restoredCovers: Int,
        val wallpaperPath: String,
        val warnings: MutableList<String>
    )

    sealed class RestoreResult {
        data class Success(val backup: RestoredBackup) : RestoreResult()
        data class Failure(val reason: String) : RestoreResult()
    }

    fun suggestedFileName(): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "GameRack-backup-$stamp.zip"
    }

    fun createBackup(
        context: Context,
        games: List<Game>,
        folders: List<PlatformFolder>,
        sortMode: SortMode,
        gridColumns: Int,
        wallpaperPath: String,
        destination: Uri
    ): Result<BackupStats> = runCatching {
        var coverCount = 0
        var backgroundCount = 0

        context.contentResolver.openOutputStream(destination, "wt")?.use { rawStream ->
            ZipOutputStream(rawStream.buffered()).use { zip ->
                val gamesArray = JSONArray()
                games.forEach { game ->
                    val obj = gameToJson(game)
                    val coverFile = CoverManager.coverFile(context, game.coverPath)
                    if (coverFile != null && coverFile.isFile) {
                        val entryName = "$COVER_ENTRY_PREFIX${game.coverPath}"
                        zip.putNextEntry(ZipEntry(entryName))
                        coverFile.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        obj.put("coverPath", entryName)
                        coverCount++
                    } else {
                        obj.put("coverPath", "")
                    }

                    val bgFile = CoverManager.coverFile(context, game.backgroundPath)
                    if (bgFile != null && bgFile.isFile) {
                        val entryName = "$BACKGROUND_ENTRY_PREFIX${game.backgroundPath}"
                        zip.putNextEntry(ZipEntry(entryName))
                        bgFile.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        obj.put("backgroundPath", entryName)
                        backgroundCount++
                    } else {
                        obj.put("backgroundPath", "")
                    }

                    gamesArray.put(obj)
                }

                var wallpaperEntry = ""
                if (wallpaperPath.isNotBlank()) {
                    val wpFile = CoverManager.coverFile(context, wallpaperPath)
                    if (wpFile != null && wpFile.isFile) {
                        val entryName = "$BACKGROUND_ENTRY_PREFIX$wallpaperPath"
                        zip.putNextEntry(ZipEntry(entryName))
                        wpFile.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        wallpaperEntry = entryName
                    }
                }

                val foldersArray = JSONArray()
                folders.forEach { folder -> foldersArray.put(folderToJson(folder)) }

                val manifest = JSONObject().apply {
                    put("app", MANIFEST_APP_ID)
                    put("formatVersion", BACKUP_FORMAT_VERSION)
                    put(
                        "createdAt",
                        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
                    )
                    put("games", gamesArray)
                    put("folders", foldersArray)
                    put("settings", JSONObject().apply {
                        put("sortMode", sortMode.id)
                        put("gridColumns", gridColumns)
                        put("wallpaperPath", wallpaperEntry)
                    })
                }

                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        } ?: error("Could not open the destination file for writing.")

        BackupStats(
            gameCount = games.size,
            folderCount = folders.size,
            coverCount = coverCount,
            backgroundCount = backgroundCount
        )
    }

    fun restoreBackup(context: Context, source: Uri): RestoreResult {
        return try {
            val manifestBytes = readManifest(context, source)
                ?: return RestoreResult.Failure("Not a GameRack backup file.")

            val manifest = JSONObject(String(manifestBytes, Charsets.UTF_8))
            if (manifest.optString("app") != MANIFEST_APP_ID) {
                return RestoreResult.Failure("Not a GameRack backup file.")
            }

            val version = manifest.optInt("formatVersion", -1)
            if (version < 1 || version > BACKUP_FORMAT_VERSION) {
                return RestoreResult.Failure("Unsupported backup format version ($version).")
            }

            val gamesArray = manifest.optJSONArray("games")
            val restoredGames = mutableListOf<Game>()
            if (gamesArray != null) {
                for (i in 0 until gamesArray.length()) {
                    val obj = gamesArray.optJSONObject(i) ?: continue
                    val game = gameFromJson(obj) ?: continue
                    game.coverPath = sanitizeRestoredFileName(obj.optString("coverPath", ""))
                    game.backgroundPath = sanitizeRestoredFileName(obj.optString("backgroundPath", ""))
                    if (restoredGames.none { it.id == game.id }) {
                        restoredGames.add(game)
                    }
                }
            }

            val foldersArray = manifest.optJSONArray("folders")
            val restoredFolders = mutableListOf<PlatformFolder>()
            if (foldersArray != null) {
                for (i in 0 until foldersArray.length()) {
                    val obj = foldersArray.optJSONObject(i) ?: continue
                    folderFromJson(obj)?.let { folder ->
                        if (restoredFolders.none { it.treeUri == folder.treeUri }) {
                            restoredFolders.add(folder)
                        }
                    }
                }
            }

            val settings = manifest.optJSONObject("settings") ?: JSONObject()
            val sortId = settings.optInt("sortMode", SortMode.NAME_ASC.id)
            val sortMode = SortMode.entries.firstOrNull { it.id == sortId } ?: SortMode.NAME_ASC
            val gridColumns = settings.optInt("gridColumns", 3).coerceIn(2, 4)
            val wallpaperPath = sanitizeRestoredFileName(settings.optString("wallpaperPath", ""))

            val coversDir = CoverManager.coversDirectory(context)
            if (!coversDir.exists() && !coversDir.mkdirs()) {
                return RestoreResult.Failure("Unable to prepare cover storage.")
            }

            var restoredCovers = 0
            val warnings = mutableListOf<String>()

            context.contentResolver.openInputStream(source)?.use { rawStream ->
                ZipInputStream(rawStream.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && (
                            entry.name.startsWith(COVER_ENTRY_PREFIX) ||
                                entry.name.startsWith(BACKGROUND_ENTRY_PREFIX)
                            )
                        ) {
                            restoredCovers += extractCoverEntry(coversDir, entry.name, zip, warnings)
                        }
                        zip.closeEntry()
                    }
                }
            } ?: return RestoreResult.Failure("Could not read the backup file.")

            restoredGames.forEach { game ->
                if (game.coverPath.isNotBlank()) {
                    val file = CoverManager.coverFile(context, game.coverPath)
                    if (file == null || !file.isFile) {
                        game.coverPath = ""
                        warnings.add("Cover missing for \"${game.title}\".")
                    }
                }
                if (game.backgroundPath.isNotBlank()) {
                    val file = CoverManager.coverFile(context, game.backgroundPath)
                    if (file == null || !file.isFile) {
                        game.backgroundPath = ""
                        warnings.add("Background missing for \"${game.title}\".")
                    }
                }
            }

            val restoredWallpaper = if (
                wallpaperPath.isNotBlank() &&
                CoverManager.coverFile(context, wallpaperPath)?.isFile == true
            ) {
                wallpaperPath
            } else {
                ""
            }

            RestoreResult.Success(
                RestoredBackup(
                    games = restoredGames,
                    folders = restoredFolders,
                    sortMode = sortMode,
                    gridColumns = gridColumns,
                    restoredCovers = restoredCovers,
                    wallpaperPath = restoredWallpaper,
                    warnings = warnings
                )
            )
        } catch (e: Exception) {
            RestoreResult.Failure("Restore failed: ${e.message ?: "unknown error"}")
        }
    }

    private fun readManifest(context: Context, source: Uri): ByteArray? {
        context.contentResolver.openInputStream(source)?.use { rawStream ->
            ZipInputStream(rawStream.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && entry.name == MANIFEST_ENTRY) {
                        return zip.readBytes()
                    }
                    zip.closeEntry()
                }
            }
        }
        return null
    }

    private fun extractCoverEntry(
        coversDir: File,
        entryName: String,
        zip: ZipInputStream,
        warnings: MutableList<String>
    ): Int {
        val fileName = sanitizeRestoredFileName(entryName)
        if (fileName.isEmpty()) {
            warnings.add("Skipped an unsafe cover entry.")
            return 0
        }

        val target = File(coversDir, fileName)
        val safe = try {
            target.canonicalPath.startsWith(coversDir.canonicalPath + File.separator)
        } catch (_: Exception) {
            false
        }
        if (!safe) {
            warnings.add("Skipped an unsafe cover entry.")
            return 0
        }

        return try {
            target.outputStream().use { zip.copyTo(it) }
            1
        } catch (_: Exception) {
            target.delete()
            warnings.add("Could not restore cover \"$fileName\".")
            0
        }
    }

    private fun sanitizeRestoredFileName(raw: String): String {
        val name = if (raw.startsWith(BACKGROUND_ENTRY_PREFIX)) {
            raw.removePrefix(BACKGROUND_ENTRY_PREFIX)
        } else {
            raw.removePrefix(COVER_ENTRY_PREFIX)
        }
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) {
            return ""
        }
        return name
    }
}

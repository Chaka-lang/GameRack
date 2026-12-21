package com.gamerack.launcher

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.util.ArrayDeque

enum class LaunchResult {
    DIRECT,
    EMULATOR_MENU,
    EMULATOR_MISSING,
    PERMISSION_LOST,
    FAILED
}

data class ScannedRom(
    val uri: String,
    val title: String,
    val extension: String
)

data class ScanResult(
    val roms: List<ScannedRom>,
    val error: String? = null
)

object RomManager {

    private data class DirEntry(
        val docId: String,
        val depth: Int,
        val dirName: String?
    )

    private data class FileHit(
        val uri: String,
        val name: String,
        val ext: String
    )

    fun scanFolder(
        context: Context,
        treeUri: Uri,
        platform: String,
        maxDepth: Int = 4
    ): ScanResult {
        val resolver = context.contentResolver
        val normalized = normalizePlatform(platform)
        val allowed = PLATFORM_EXTENSIONS[normalized]
        val results = mutableListOf<ScannedRom>()

        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return ScanResult(emptyList(), "Invalid folder URI.")
        }

        val queue = ArrayDeque<DirEntry>()
        val visited = mutableSetOf(rootDocId)
        queue.addLast(DirEntry(rootDocId, 0, null))

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        try {
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    current.docId
                )

                val filesInDir = mutableListOf<FileHit>()
                var hasM3u = false

                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (cursor.moveToNext()) {
                        if (idCol < 0 || nameCol < 0 || mimeCol < 0) continue
                        val childId = cursor.getString(idCol) ?: continue
                        val childName = cursor.getString(nameCol) ?: continue
                        val childMime = cursor.getString(mimeCol) ?: ""

                        if (childName.startsWith(".")) continue

                        if (childMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (current.depth < maxDepth && visited.add(childId)) {
                                queue.addLast(DirEntry(childId, current.depth + 1, childName))
                            }
                        } else {
                            val ext = childName.substringAfterLast('.', "").lowercase()
                            if (ext.isEmpty()) continue
                            val matches = if (allowed != null) ext in allowed else ext != "txt" && ext != "jpg" && ext != "png" && ext != "xml"
                            if (matches) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                filesInDir.add(FileHit(docUri.toString(), childName, ext))
                                if (ext == "m3u") hasM3u = true
                            }
                        }
                    }
                }

                filesInDir.forEach { hit ->
                    if (hasM3u && hit.ext == "cue") return@forEach
                    results.add(
                        ScannedRom(
                            uri = hit.uri,
                            title = cleanRomTitle(hit.name, current.dirName),
                            extension = hit.ext
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return ScanResult(emptyList(), "Folder permission revoked. Re-link folder.")
        } catch (e: Exception) {
            return ScanResult(emptyList(), e.message ?: "Scan failed.")
        }

        return ScanResult(results.distinctBy { it.uri })
    }

    fun getDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) {
                        val name = cursor.getString(col)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to path segment
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Game"
    }

    fun isPackageInstalled(pm: PackageManager, packageId: String): Boolean {
        if (packageId.isBlank()) return false
        return try {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageId, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getAppLabel(pm: PackageManager, packageId: String): String {
        return try {
            @Suppress("DEPRECATION")
            val info = pm.getApplicationInfo(packageId, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageId
        }
    }

    fun findInstalledEmulators(
        pm: PackageManager,
        platform: String
    ): List<Pair<String, String>> {
        val preferred = KNOWN_EMULATOR_PACKAGES[normalizePlatform(platform)].orEmpty()
        val installedPreferred = preferred
            .filter { isPackageInstalled(pm, it) }
            .map { it to getAppLabel(pm, it) }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        @Suppress("DEPRECATION")
        val others = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { pair -> installedPreferred.none { it.first == pair.first } }
            .sortedBy { it.second.lowercase() }

        return installedPreferred + others
    }

    fun findDefaultEmulator(pm: PackageManager, platform: String): String {
        val preferred = KNOWN_EMULATOR_PACKAGES[normalizePlatform(platform)].orEmpty()
        return preferred.firstOrNull { isPackageInstalled(pm, it) } ?: ""
    }

    fun launchRom(context: Context, game: Game): LaunchResult {
        val pm = context.packageManager
        val targetPkg = game.emulatorPackage.ifBlank {
            findDefaultEmulator(pm, game.platform)
        }

        if (targetPkg.isBlank() || !isPackageInstalled(pm, targetPkg)) {
            return LaunchResult.EMULATOR_MISSING
        }

        val romUri = try {
            Uri.parse(game.romUri)
        } catch (_: Exception) {
            return LaunchResult.FAILED
        }

        val mimeCandidates = listOf("application/octet-stream", "*/*")
        for (mime in mimeCandidates) {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(romUri, mime)
                setPackage(targetPkg)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("game", romUri)
            }
            try {
                context.startActivity(viewIntent)
                return LaunchResult.DIRECT
            } catch (_: SecurityException) {
                return LaunchResult.PERMISSION_LOST
            } catch (_: ActivityNotFoundException) {
                // Try next MIME type
            } catch (_: Exception) {
                // Fallback below
                break
            }
        }

        val fallback = pm.getLaunchIntentForPackage(targetPkg) ?: return LaunchResult.FAILED
        return try {
            context.startActivity(fallback)
            LaunchResult.EMULATOR_MENU
        } catch (_: Exception) {
            LaunchResult.FAILED
        }
    }
}

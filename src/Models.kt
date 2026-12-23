package com.gamerack.launcher

import org.json.JSONObject

const val MAX_CUSTOM_PLATFORM_LENGTH = 16

val KNOWN_PLATFORM_ORDER = listOf(
    "Android", "NDS", "3DS", "GBA", "GBC", "GB",
    "PSP", "PS1", "PS2", "PS Vita",
    "Switch", "Wii", "GameCube", "N64", "SNES",
    "Dreamcast", "PC"
)

val PLATFORM_ALIASES = mapOf(
    "android" to "Android",
    "native android" to "Android",
    "ds" to "NDS",
    "nds" to "NDS",
    "nintendo ds" to "NDS",
    "3ds" to "3DS",
    "nintendo 3ds" to "3DS",
    "gba" to "GBA",
    "gbc" to "GBC",
    "gb" to "GB",
    "psp" to "PSP",
    "ps1" to "PS1",
    "psx" to "PS1",
    "psone" to "PS1",
    "ps2" to "PS2",
    "vita" to "PS Vita",
    "psvita" to "PS Vita",
    "ps vita" to "PS Vita",
    "switch" to "Switch",
    "nsw" to "Switch",
    "nintendo switch" to "Switch",
    "wii" to "Wii",
    "gc" to "GameCube",
    "gamecube" to "GameCube",
    "n64" to "N64",
    "snes" to "SNES",
    "sfc" to "SNES",
    "dreamcast" to "Dreamcast",
    "dc" to "Dreamcast",
    "pc" to "PC",
    "windows" to "PC",
    "winlator" to "PC"
)

val PLATFORM_EXTENSIONS = mapOf(
    "PSP" to setOf("iso", "cso", "chd", "pbp"),
    "PS1" to setOf("m3u", "chd", "pbp", "cue"),
    "PS2" to setOf("iso", "chd", "gz"),
    "PS Vita" to setOf("vpk"),
    "NDS" to setOf("nds"),
    "3DS" to setOf("3ds", "cci"),
    "GBA" to setOf("gba"),
    "GBC" to setOf("gbc"),
    "GB" to setOf("gb"),
    "Switch" to setOf("nsp", "xci"),
    "Wii" to setOf("wbfs", "rvz", "iso"),
    "GameCube" to setOf("rvz", "iso", "gcm"),
    "N64" to setOf("z64", "n64", "v64"),
    "SNES" to setOf("sfc", "smc"),
    "Dreamcast" to setOf("chd", "cdi", "gdi")
)

private val UNAMBIGUOUS_EXTENSIONS = mapOf(
    "cso" to "PSP",
    "nds" to "NDS",
    "3ds" to "3DS",
    "cci" to "3DS",
    "gba" to "GBA",
    "gbc" to "GBC",
    "gb" to "GB",
    "nsp" to "Switch",
    "xci" to "Switch",
    "wbfs" to "Wii",
    "gcm" to "GameCube",
    "z64" to "N64",
    "n64" to "N64",
    "v64" to "N64",
    "sfc" to "SNES",
    "smc" to "SNES",
    "cdi" to "Dreamcast",
    "gdi" to "Dreamcast",
    "vpk" to "PS Vita"
)

val KNOWN_EMULATOR_PACKAGES = mapOf(
    "PSP" to listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"),
    "PS1" to listOf("com.github.stenzek.duckstation", "com.epsxe.ePSXe", "com.retroarch.aarch64", "com.retroarch"),
    "PS2" to listOf("xyz.aethersx2.android"),
    "PS Vita" to listOf("org.vita3k.emulator"),
    "NDS" to listOf("com.dsemu.drastic", "me.magnum.melonds", "com.retroarch.aarch64", "com.retroarch"),
    "3DS" to listOf("org.citra.citra_emu", "io.github.lime3ds.android"),
    "GBA" to listOf("com.fastemulator.gba", "com.explusalpha.GbaEmu", "com.retroarch.aarch64", "com.retroarch"),
    "GBC" to listOf("com.fastemulator.gbc", "com.explusalpha.GbcEmu", "com.retroarch.aarch64", "com.retroarch"),
    "GB" to listOf("com.fastemulator.gbc", "com.retroarch.aarch64", "com.retroarch"),
    "Switch" to listOf("org.yuzu.yuzu_emu", "org.sudachi.sudachi_emu"),
    "Wii" to listOf("org.dolphinemu.dolphinemu"),
    "GameCube" to listOf("org.dolphinemu.dolphinemu"),
    "N64" to listOf("org.mupen64plusae.v3.fzurita", "com.retroarch.aarch64", "com.retroarch"),
    "SNES" to listOf("com.explusalpha.Snes9xPlus", "com.retroarch.aarch64", "com.retroarch"),
    "Dreamcast" to listOf("io.recompiled.redream", "com.flycast.emulator", "com.reicast.emulator")
)

val ALL_KNOWN_EMULATOR_PACKAGES: Set<String> =
    KNOWN_EMULATOR_PACKAGES.values.flatten().toSet()

enum class EntryType {
    APP, ROM
}

enum class SortMode(val id: Int, val label: String) {
    NAME_ASC(1, "Name (A-Z)"),
    NAME_DESC(2, "Name (Z-A)"),
    FAVORITES_FIRST(3, "Favorites First"),
    RECENTLY_ADDED(4, "Recently Added")
}

enum class HeaderIcon {
    SEARCH, ADD, SORT, GRID, CLOSE, CHEVRON_RIGHT,
    LIBRARY, HEART, GEAR
}

const val DETAILS_STYLE_DEFAULT = 0
const val DETAILS_STYLE_GLOSS = 1
const val DETAILS_STYLE_ACCENT = 2

val DETAILS_STYLE_LABELS = listOf(
    "Dark Forest",
    "Nova Wave",
    "Green Pulse"
)

val DETAILS_STYLE_DESCRIPTIONS = listOf(
    "Misty pine forest under a faint green moon, painted over its own bundled artwork. The original GameRack look.",
    "Play-inspired deep blue artwork with flowing waves and floating face-button glyphs, plus a glossy cover shine.",
    "Xbox-inspired neon green artwork with glowing A-B-X-Y buttons; the Play button takes the cover's dominant color."
)

data class Game(
    val id: String,
    val entryType: EntryType,
    val packageId: String,
    var title: String,
    var description: String = "",
    var favorite: Boolean = false,
    var platform: String = "Android",
    val romUri: String = "",
    var emulatorPackage: String = "",
    var coverPath: String = "",
    var developer: String = "",
    var genre: String = "",
    var releaseDate: String = ""
)

data class PlatformFolder(
    val platform: String,
    val treeUri: String,
    val emulatorPackage: String
)

fun gameToJson(game: Game): JSONObject {
    return JSONObject().apply {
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
        put("developer", game.developer)
        put("genre", game.genre)
        put("releaseDate", game.releaseDate)
    }
}

fun gameFromJson(item: JSONObject): Game? {
    val id = item.optString("id", "").trim()
    if (id.isEmpty()) return null

    val typeRaw = item.optString("entryType", EntryType.APP.name)
    val entryType = try {
        EntryType.valueOf(typeRaw)
    } catch (_: IllegalArgumentException) {
        EntryType.APP
    }

    return Game(
        id = id,
        entryType = entryType,
        packageId = item.optString("packageId", ""),
        title = item.optString("title", "Untitled"),
        platform = normalizePlatform(item.optString("platform", "Android")),
        description = item.optString("description", ""),
        favorite = item.optBoolean("favorite", false),
        romUri = item.optString("romUri", ""),
        emulatorPackage = item.optString("emulatorPackage", ""),
        coverPath = item.optString("coverPath", ""),
        developer = item.optString("developer", ""),
        genre = item.optString("genre", ""),
        releaseDate = item.optString("releaseDate", "")
    )
}

fun folderToJson(folder: PlatformFolder): JSONObject {
    return JSONObject().apply {
        put("platform", normalizePlatform(folder.platform))
        put("treeUri", folder.treeUri)
        put("emulatorPackage", folder.emulatorPackage)
    }
}

fun folderFromJson(item: JSONObject): PlatformFolder? {
    val treeUri = item.optString("treeUri", "").trim()
    if (treeUri.isEmpty()) return null

    return PlatformFolder(
        platform = normalizePlatform(item.optString("platform", "PSP")),
        treeUri = treeUri,
        emulatorPackage = item.optString("emulatorPackage", "")
    )
}

fun normalizePlatform(raw: String): String {
    val cleaned = raw.trim().replace(Regex("\\s+"), " ")
    if (cleaned.isEmpty()) return "Android"
    PLATFORM_ALIASES[cleaned.lowercase()]?.let { return it }
    val limited = if (cleaned.length > MAX_CUSTOM_PLATFORM_LENGTH) {
        cleaned.substring(0, MAX_CUSTOM_PLATFORM_LENGTH).trim()
    } else {
        cleaned
    }
    return limited.ifEmpty { "Android" }
}

fun guessPlatformFromExtension(fileName: String): String? {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    if (ext.isEmpty()) return null
    return UNAMBIGUOUS_EXTENSIONS[ext]
}

fun cleanRomTitle(fileName: String, parentDirName: String? = null): String {
    val base = if (
        fileName.equals("EBOOT.PBP", ignoreCase = true) &&
        !parentDirName.isNullOrBlank()
    ) {
        val upper = parentDirName.trim().uppercase()
        if (upper in setOf("GAME", "PSP", "ISO", "ROM", "ROMS", "GAMES")) {
            fileName.substringBeforeLast('.')
        } else {
            parentDirName.trim()
        }
    } else {
        fileName.substringBeforeLast('.')
    }

    return base
        .replace(Regex("""\([^)]*\)"""), "")
        .replace(Regex("""\[[^\]]*]"""), "")
        .replace('_', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()
        .ifEmpty { fileName.substringBeforeLast('.') }
}

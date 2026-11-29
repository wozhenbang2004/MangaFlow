package dev.mangaflow.galgame

private fun releaseGame(
    key: String,
    title: String,
    page: String,
    cover: String? = null,
    artwork: String? = null,
    synopsis: String = "",
    vararg files: GalDirectDownload,
) = GalOnlineGame("creator:$key", GalSource.AUTHOR, title, page, cover, artwork, synopsis, directFiles = files.toList())

/** Public game files from the actual authors' pinned releases; assets are fetched from their origin on demand. */
internal val galDirectCatalog = listOf(
    releaseGame(
        "zanka", "残夏 -The Last Tide-", "https://github.com/chucinigerenji/zanka/releases/tag/v0.1.0",
        "https://raw.githubusercontent.com/chucinigerenji/zanka/main/docs/img/hero.png",
        "https://raw.githubusercontent.com/chucinigerenji/zanka/main/docs/img/cg_moon_sea.png",
        "作者发行的中文视觉小说。",
        GalDirectDownload("Windows 便携版 · ZIP", "https://github.com/chucinigerenji/zanka/releases/download/v0.1.0/Zanka-Windows-x86_64-v0.1.0.zip",
            "Zanka-Windows-x86_64-v0.1.0.zip", GalDownloadPlatform.WINDOWS, "bb6b8dc06e050e49c7f0d7ad6bc9c34f5332c972c5283957d4c00b220abea50b"),
        GalDirectDownload("Android ARM64 · APK", "https://github.com/chucinigerenji/zanka/releases/download/v0.1.0/Zanka-Android-arm64-v0.1.0.apk",
            "Zanka-Android-arm64-v0.1.0.apk", GalDownloadPlatform.ANDROID, "5c9a789369a526341fedf558d99f5b64f0a54a829761e10f08e334b1827157c7"),
    ),
    releaseGame(
        "morning-dusk", "晨昏线未眠", "https://github.com/MisakaMikoto114514hhh/MorningDuskLine/releases/tag/v1.0.0",
        "https://raw.githubusercontent.com/MisakaMikoto114514hhh/MorningDuskLine/main/assets/screenshot-main-menu.png",
        "https://raw.githubusercontent.com/MisakaMikoto114514hhh/MorningDuskLine/main/assets/screenshot-main-menu.png",
        "作者公开发布的中文 Ren’Py 视觉小说。",
        GalDirectDownload("Windows 安装版 · EXE", "https://github.com/MisakaMikoto114514hhh/MorningDuskLine/releases/download/v1.0.0/MorningDuskLine-Windows-Setup-v1.0.0.exe",
            "MorningDuskLine-Windows-Setup-v1.0.0.exe", GalDownloadPlatform.WINDOWS, "8a570a49fa298226ac0d8f4becb1edb8c29e964a2ef15a1426049cb236ee4acb"),
        GalDirectDownload("Android 安装包 · APK", "https://github.com/MisakaMikoto114514hhh/MorningDuskLine/releases/download/v1.0.0/MorningDuskLine-Android-v1.0.0.apk",
            "MorningDuskLine-Android-v1.0.0.apk", GalDownloadPlatform.ANDROID, "c59563d387d74cfbf7d9bd2aaf1ae8492f46179671beead8fb0693975747ee3c"),
    ),
    releaseGame(
        "last-emulator", "Last Emulator", "https://github.com/game-de-it/last-emulator-web/releases/tag/v1.0.0",
        null, null, "作者公开发行的视觉小说。",
        GalDirectDownload("Windows 便携版 · ZIP", "https://github.com/game-de-it/last-emulator-web/releases/download/v1.0.0/LastEmulator-windows.zip",
            "LastEmulator-windows.zip", GalDownloadPlatform.WINDOWS, "743ea2383d7ef8be15707ff5ed7a6c2e4da9275aad45eb077011b408787ec28f"),
        GalDirectDownload("Android 安装包 · APK", "https://github.com/game-de-it/last-emulator-web/releases/download/v1.0.0/LastEmulator-release.apk",
            "LastEmulator-release.apk", GalDownloadPlatform.ANDROID, "d6d0fed3b9b3df79c9528e44dda690eee07fd1ca850644c9c08ebb9948e66b36"),
    ),
    releaseGame(
        "ksre", "Katawa Shoujo: Re-Engineered", "https://github.com/fleetingheart/ksre/releases/tag/v2.0.5",
        null, null, "Fleeting Heartbeat 发行的重制引擎版，含简体及繁体中文。",
        GalDirectDownload("Windows 便携版 · ZIP", "https://github.com/fleetingheart/ksre/releases/download/v2.0.5/KSRE-win.zip",
            "KSRE-win.zip", GalDownloadPlatform.WINDOWS, "e0caaf8d831872540a63738053a99f2e80ed4c4fc849065bcd4cfbe876c8b723"),
        GalDirectDownload("Android 作者版 · APK", "https://github.com/fleetingheart/ksre/releases/download/v2.0.5/sh.fhs.ksre-release.apk",
            "sh.fhs.ksre-release.apk", GalDownloadPlatform.ANDROID, "a095860d39316fa1e4cc44f5d29a913503184b7d4d995111c40b0465be8df2e3"),
    ),
    releaseGame(
        "narcissu2", "Narcissu 2", "https://www.neechin.net/narcissu2/140/narcissu-2-download-page",
        null, null, "英文本地化团队公开发布的视觉小说。",
        GalDirectDownload("Windows 安装版 · EXE", "https://www.neechin.net/file_download/25/%5BDenpa%5D_Narcissu_2_Eng_%5Bwin32%5D.exe",
            "Narcissu-2-English-Windows.exe", GalDownloadPlatform.WINDOWS),
    ),
    releaseGame(
        "everyday", "Everyday", "https://zenodo.org/records/10929245",
        null, null, "作者通过 Zenodo 发行的开放许可视觉小说。",
        GalDirectDownload("Windows 便携版 · ZIP", "https://zenodo.org/api/records/10929245/files/Everyday-0.8.5-pc.zip/content",
            "Everyday-0.8.5-pc.zip", GalDownloadPlatform.WINDOWS),
    ),
)

internal fun galAuthorGameForDevice(game: GalOnlineGame): GalOnlineGame {
    val files = game.directFiles.filter(GalDirectDownload::isUsable)
    return game.copy(directFiles = files, platformNote = files.firstOrNull()?.platform?.title)
}

internal fun browseGalAuthorReleases(query: String): List<GalOnlineGame> = galDirectCatalog.asSequence().filter { game ->
    query.isBlank() || game.title.contains(query, ignoreCase = true) || game.key.contains(query, ignoreCase = true)
}.map(::galAuthorGameForDevice).filter { it.directFiles.isNotEmpty() }.toList()

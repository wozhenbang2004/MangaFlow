package dev.mangaflow.reader

import dev.mangaflow.platform.PlatformContext

// Novel workspace is not available on iOS.
internal actual suspend fun withNovelVoice(context: PlatformContext, speed: Int, language: String, session: suspend (NovelVoice) -> Unit) {
    throw NovelVoiceUnavailable("当前平台暂不支持听书")
}

package dev.mangaflow.novel

import dev.mangaflow.platform.PlatformContext

/** Novel downloads are not exposed on iOS. */
internal actual suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean) = Unit

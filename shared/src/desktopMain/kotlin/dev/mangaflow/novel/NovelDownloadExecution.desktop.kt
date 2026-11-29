package dev.mangaflow.novel

import dev.mangaflow.platform.PlatformContext

/** Windows drains its persisted queue in the application process. */
internal actual suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean) = Unit

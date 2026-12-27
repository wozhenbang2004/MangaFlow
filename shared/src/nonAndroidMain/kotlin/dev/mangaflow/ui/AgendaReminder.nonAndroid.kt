package dev.mangaflow.ui

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind

@androidx.compose.runtime.Composable
internal actual fun rememberAgendaPermission(result: (Boolean) -> Unit): () -> Unit = { result(true) }

internal actual suspend fun scheduleAgendaReminders(context: PlatformContext, enabled: Boolean): String? =
    if (!enabled || platformKind == PlatformKind.DESKTOP) null else "本平台暂不提供日程提醒。"

internal actual suspend fun agendaDelivery(context: PlatformContext, enabled: Boolean): AgendaDelivery =
    AgendaDelivery.AVAILABLE

internal actual fun openAgendaNotifications(context: PlatformContext): Boolean = false

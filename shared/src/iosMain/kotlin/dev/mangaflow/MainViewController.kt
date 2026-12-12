@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.mangaflow

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import dev.mangaflow.platform.PlatformContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSBundle
import platform.UIKit.UIViewController
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound

/** SwiftUI's sole content controller hosts the complete shared MangaFlow application. */
fun MainViewController(): UIViewController {
    val context = object : PlatformContext() {}
    initializeMangaFlow(context)
    return ComposeUIViewController {
        MangaFlowHost(context, openingArt = { remember { launchAtlas() } }, onRequestNotifications = {
            UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound,
            ) { _, _ -> }
        })
    }
}

private fun launchAtlas(): ImageBitmap? = runCatching {
    val bundle = NSBundle.mainBundle.resourcePath ?: return null
    val bytes = FileSystem.SYSTEM.read("$bundle/kayo_opening.webp".toPath()) { readByteArray() }
    org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

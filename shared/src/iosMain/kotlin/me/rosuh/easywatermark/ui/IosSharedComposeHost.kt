package me.rosuh.easywatermark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.theme.AppTheme
import platform.UIKit.UIViewController

/**
 * iOS host boundary for shared Compose Multiplatform UI: DEBUG witnesses the SwiftUI shell can embed
 * as a UIViewController to render a commonMain screen from the `Shared.framework`.
 */
object IosSharedComposeHost {
    fun launchScreenShellWitness(): UIViewController = ComposeUIViewController {
        AppTheme {
            LaunchScreen(
                onPickImage = {},
                onGoAbout = {},
                startLogoAnimation = false,
            )
        }
    }

    fun galleryDialogShellWitness(): UIViewController = ComposeUIViewController {
        AppTheme {
            var images by remember {
                mutableStateOf(
                    List(8) { index ->
                        Image(
                            id = index,
                            uri = MediaRef("ios-gallery-witness-$index"),
                            name = "Gallery witness ${index + 1}",
                            size = 0L,
                            date = 0L,
                        )
                    }
                )
            }

            GalleryDialogShell(
                images = images,
                title = "Photos",
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(),
                onLoadImages = {},
                onDismiss = {},
                onImageSelected = { _, index, isSelected ->
                    images = images.mapIndexed { itemIndex, image ->
                        if (itemIndex == index) image.copy(check = isSelected) else image
                    }
                },
                onPickImageViaSystem = {},
            ) { image, _, thumbnailModifier ->
                val color = when (image.id % 4) {
                    0 -> MaterialTheme.colorScheme.primaryContainer
                    1 -> MaterialTheme.colorScheme.secondaryContainer
                    2 -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                Box(thumbnailModifier.background(color))
            }
        }
    }

    fun aboutScreenShellWitness(): UIViewController = ComposeUIViewController {
        AppTheme {
            AboutScreen(
                version = "iOS shared witness",
                rateUrl = "",
                showBounds = false,
                onToggleBounds = {},
                onOpenSource = {},
                onOpenLink = {},
                onBack = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

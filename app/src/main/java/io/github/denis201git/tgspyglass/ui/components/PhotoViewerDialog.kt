package io.github.denis201git.tgspyglass.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.denis201git.tgspyglass.model.Media
import io.github.denis201git.tgspyglass.ui.localization.LocalStrings
import io.github.denis201git.tgspyglass.utils.downloadMedia
import io.github.denis201git.tgspyglass.utils.shareMedia
import kotlinx.coroutines.launch

@Composable
fun PhotoViewerDialog(
    media: Media,
    onDismiss: () -> Unit
) {

    val context = LocalContext.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()

    var isSharing by remember { mutableStateOf(false) }

    val image = media.thumbUrl?.takeIf { it.isNotBlank() } ?: media.url
    val actionUrl = image

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {

            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp)
            ) {

                IconButton(
                    onClick = {
                        scope.launch {
                            val ok = downloadMedia(context, actionUrl, "photo")
                            val message = when {
                                !ok -> strings.downloadFailed
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> strings.downloadComplete
                                else -> strings.downloadStarted
                            }
                            Toast.makeText(
                                context,
                                message,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    Icon(
                        imageVector = AppIcons.Download(),
                        contentDescription = strings.download,
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = {
                        if (isSharing) return@IconButton
                        isSharing = true
                        scope.launch {
                            try {
                                val ok = shareMedia(context, actionUrl, "photo")
                                if (!ok) {
                                    Toast.makeText(
                                        context,
                                        strings.shareFailed,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            } finally {
                                isSharing = false
                            }
                        }
                    },
                    enabled = !isSharing
                ) {
                    Icon(
                        imageVector = AppIcons.Share(),
                        contentDescription = strings.share,
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = onDismiss
                ) {
                    Icon(
                        imageVector = AppIcons.Close(),
                        contentDescription = strings.close,
                        tint = Color.White
                    )
                }

            }

        }

    }

}

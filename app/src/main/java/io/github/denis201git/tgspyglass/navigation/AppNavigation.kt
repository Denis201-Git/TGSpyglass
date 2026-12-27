package io.github.denis201git.tgspyglass.navigation

import androidx.compose.runtime.staticCompositionLocalOf

class AppNavigation(
    val openChannel: (String, Int?) -> Unit
)

val LocalAppNavigation = staticCompositionLocalOf<AppNavigation> {
    error("AppNavigation is not provided")
}

package dev.local.physicstoolbox.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

object Palette {
    val orange = Color(0xFFFF9500)
    val teal = Color(0xFF30B0C7)
    val pink = Color(0xFFFF2D55)
    val indigo = Color(0xFF5856D6)
    val green = Color(0xFF34C759)
    val red = Color(0xFFFF3B30)
    val blue = Color(0xFF007AFF)
    val yellow = Color(0xFFFFCC00)
    val purple = Color(0xFFAF52DE)
    val axisX = Color(0xFFE5484D)
    val axisY = Color(0xFF30A46C)
    val axisZ = Color(0xFF3E63DD)
}

@Composable
fun PhysicsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Palette.blue)
        else -> lightColorScheme(primary = Palette.blue)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

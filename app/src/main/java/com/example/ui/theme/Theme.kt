package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MalikColorScheme = darkColorScheme(
  primary = MalikCyan,
  onPrimary = Color(0xFF002029),
  primaryContainer = Color(0xFF004D5C),
  onPrimaryContainer = Color(0xFFBCEBFF),
  
  secondary = MalikVioletBright,
  onSecondary = Color(0xFF2E004E),
  secondaryContainer = Color(0xFF4C0F7C),
  onSecondaryContainer = Color(0xFFF3DAFF),
  
  tertiary = MalikAmber,
  onTertiary = Color(0xFF3E2800),
  tertiaryContainer = Color(0xFF5B3D00),
  onTertiaryContainer = Color(0xFFFFE08B),
  
  background = MalikDarkBg,
  onBackground = MalikTextPrimary,
  surface = MalikSurface,
  onSurface = MalikTextPrimary,
  surfaceVariant = MalikSurfaceVariant,
  onSurfaceVariant = MalikTextSecondary,
  
  outline = MalikBorder,
  outlineVariant = MalikSurfaceHighlight,
  error = MalikRed,
  onError = Color.White
)

@Composable
fun MalikAiTheme(
  darkTheme: Boolean = true, // Default to futuristic immersive dark mode
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = MalikColorScheme,
    typography = Typography,
    content = content
  )
}

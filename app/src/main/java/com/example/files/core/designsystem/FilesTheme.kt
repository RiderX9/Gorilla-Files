package com.example.files.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicColorScheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.files.R
import com.example.files.domain.model.AccentChoice
import com.example.files.domain.model.AppFontStyle
import com.example.files.domain.model.FileCategory
import com.example.files.domain.model.ThemeMode

@Immutable
data class FilesColorTokens(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val ink: Color,
    val mute: Color,
    val line: Color,
    val accent: Color,
    val accentInk: Color,
    val seeAllAccent: Color,
    val glass: Color,
    val track: Color,
    val c1Green: Color,
    val c2Amber: Color,
    val c3Blue: Color,
    val c4Red: Color,
    val c5Purple: Color,
    val appsTeal: Color,
    val rootSlate: Color,
    val archiveNeutral: Color,
    val danger: Color,
    val viewerDanger: Color,
    val starGold: Color,
    val folderColor: Color = accent
) {
    fun colorForCategory(category: FileCategory): Color = when (category) {
        FileCategory.IMAGES -> c3Blue
        FileCategory.VIDEOS -> c4Red
        FileCategory.AUDIO -> c5Purple
        FileCategory.DOCUMENTS -> c2Amber
        FileCategory.DOWNLOADS -> c1Green
        FileCategory.APPS -> appsTeal
        FileCategory.ARCHIVES -> archiveNeutral
        FileCategory.TEXT -> archiveNeutral
        FileCategory.OTHER -> c1Green
    }

    fun colorForRootFolderName(folderName: String): Color = when (folderName) {
        "DCIM", "Pictures", "Screenshots" -> c3Blue
        "Movies" -> c4Red
        "Music", "Recordings", "Alarms" -> c5Purple
        "Documents" -> c2Amber
        "Download", "Android" -> c1Green
        else -> folderColor
    }
}

val LightFilesColors = FilesColorTokens(
    isDark = false,
    bg = Color(0xFFEEF2EE),
    surface = Color(0xFFFFFFFF),
    ink = Color(0xFF14201A),
    mute = Color(0xFF66756C),
    line = Color(0xFFDDE5DE),
    accent = Color(0xFF1F9D5C),
    accentInk = Color(0xFFFFFFFF),
    seeAllAccent = Color(0xFF168049),
    glass = Color(0xB8FFFFFF), // rgba(255,255,255,0.72)
    track = Color(0xFFDFE7E0),
    c1Green = Color(0xFF1F9D5C),
    c2Amber = Color(0xFFE3A23B),
    c3Blue = Color(0xFF4F8FD9),
    c4Red = Color(0xFFD9645A),
    c5Purple = Color(0xFF8A6FD1),
    appsTeal = Color(0xFF3AA6A0),
    rootSlate = Color(0xFF5B6B78),
    archiveNeutral = Color(0xFF6B7A72),
    danger = Color(0xFFD9453A),
    viewerDanger = Color(0xFFFF7B72),
    starGold = Color(0xFFF5C542),
    folderColor = Color(0xFF1F9D5C)
)

val DarkFilesColors = FilesColorTokens(
    isDark = true,
    bg = Color(0xFF0D1210),
    surface = Color(0xFF161E19),
    ink = Color(0xFFE9F1EC),
    mute = Color(0xFF8A9A90),
    line = Color(0xFF233029),
    accent = Color(0xFF8FE3B0),
    accentInk = Color(0xFF0D1A12),
    seeAllAccent = Color(0xFF8FE3B0),
    glass = Color(0xAD202C25), // rgba(32,44,37,0.68)
    track = Color(0xFF233029),
    c1Green = Color(0xFF1F9D5C),
    c2Amber = Color(0xFFE3A23B),
    c3Blue = Color(0xFF4F8FD9),
    c4Red = Color(0xFFD9645A),
    c5Purple = Color(0xFF8A6FD1),
    appsTeal = Color(0xFF3AA6A0),
    rootSlate = Color(0xFF5B6B78),
    archiveNeutral = Color(0xFF6B7A72),
    danger = Color(0xFFD9453A),
    viewerDanger = Color(0xFFFF7B72),
    starGold = Color(0xFFF5C542),
    folderColor = Color(0xFF8FE3B0)
)

val AmoledFilesColors = DarkFilesColors.copy(
    bg = Color(0xFF000000),
    surface = Color(0xFF141A16),
    line = Color(0xFF202A24),
    track = Color(0xFF1A221D),
    glass = Color(0xD9101612)
)

val BricolageGrotesqueFamily = FontFamily(
    Font(R.font.bricolage_grotesque_regular, FontWeight.Normal),
    Font(R.font.bricolage_grotesque_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_grotesque_extrabold, FontWeight.ExtraBold)
)

private val ComicSansFamily = FontFamily(
    Font(R.font.comic_regular, FontWeight.Normal),
    Font(R.font.comic_bold, FontWeight.SemiBold),
    Font(R.font.comic_bold, FontWeight.Bold),
    Font(R.font.comic_bold, FontWeight.ExtraBold)
)

private val ZillaSlabFamily = FontFamily(
    Font(R.font.zilla_regular, FontWeight.Normal),
    Font(R.font.zilla_bold, FontWeight.SemiBold),
    Font(R.font.zilla_bold, FontWeight.Bold),
    Font(R.font.zilla_bold, FontWeight.ExtraBold)
)

private val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_regular, FontWeight.Normal),
    Font(R.font.jetbrains_bold, FontWeight.SemiBold),
    Font(R.font.jetbrains_bold, FontWeight.Bold),
    Font(R.font.jetbrains_bold, FontWeight.ExtraBold)
)

private val SfProFamily = FontFamily(
    Font(R.font.sf_pro_bold, FontWeight.Normal),
    Font(R.font.sf_pro_bold, FontWeight.SemiBold),
    Font(R.font.sf_pro_bold, FontWeight.Bold),
    Font(R.font.sf_pro_bold, FontWeight.ExtraBold)
)

private val LinotteFamily = FontFamily(
    Font(R.font.linotte_regular, FontWeight.Normal),
    Font(R.font.linotte_bold, FontWeight.SemiBold),
    Font(R.font.linotte_bold, FontWeight.Bold),
    Font(R.font.linotte_bold, FontWeight.ExtraBold)
)

fun fontFamilyFor(style: AppFontStyle): FontFamily = when (style) {
    AppFontStyle.DEFAULT -> BricolageGrotesqueFamily
    AppFontStyle.SYSTEM -> FontFamily.Default
    AppFontStyle.COMIC_SANS -> ComicSansFamily
    AppFontStyle.ZILLA_SLAB -> ZillaSlabFamily
    AppFontStyle.JETBRAINS_MONO -> JetBrainsMonoFamily
    AppFontStyle.SF_PRO -> SfProFamily
    AppFontStyle.LINOTTE -> LinotteFamily
}

fun filesTypographyFor(fontFamily: FontFamily): Typography {
    val defaults = Typography()
    return Typography(
        displayLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 40.sp,
            lineHeight = 40.sp,
            letterSpacing = (-1.2).sp
        ),
        displayMedium = defaults.displayMedium.copy(fontFamily = fontFamily),
        displaySmall = defaults.displaySmall.copy(fontFamily = fontFamily),
        headlineLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 34.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.68).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 26.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.52).sp
        ),
        headlineSmall = defaults.headlineSmall.copy(fontFamily = fontFamily),
        titleLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            lineHeight = 23.sp
        ),
        titleMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            letterSpacing = (-0.16).sp
        ),
        titleSmall = defaults.titleSmall.copy(fontFamily = fontFamily),
        bodyLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 20.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 19.6.sp
        ),
        bodySmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.5.sp,
            lineHeight = 16.5.sp
        ),
        labelLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 18.sp
        ),
        labelMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 15.sp
        ),
        labelSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 11.sp,
            lineHeight = 14.sp
        )
    )
}

val LocalFilesTypography = staticCompositionLocalOf {
    filesTypographyFor(BricolageGrotesqueFamily)
}

fun filesEmphasizedTypographyFor(fontFamily: FontFamily): Typography {
    val base = filesTypographyFor(fontFamily)
    return Typography(
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.4).sp),
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.25).sp),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Bold),
        bodyLarge = base.bodyLarge.copy(fontWeight = FontWeight.Bold),
        bodyMedium = base.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        bodySmall = base.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Bold),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold)
    )
}

val LocalFilesEmphasizedTypography = staticCompositionLocalOf {
    filesEmphasizedTypographyFor(BricolageGrotesqueFamily)
}

object FilesTypography {
    val emphasized: Typography
        @Composable @ReadOnlyComposable get() = LocalFilesEmphasizedTypography.current
    val displayLarge: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.displayLarge
    val displayMedium: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.displayMedium
    val displaySmall: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.displaySmall
    val headlineLarge: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.headlineLarge
    val headlineMedium: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.headlineMedium
    val headlineSmall: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.headlineSmall
    val titleLarge: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.titleLarge
    val titleMedium: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.titleMedium
    val titleSmall: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.titleSmall
    val bodyLarge: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.bodyLarge
    val bodyMedium: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.bodyMedium
    val bodySmall: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.bodySmall
    val labelLarge: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.labelLarge
    val labelMedium: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.labelMedium
    val labelSmall: TextStyle
        @Composable @ReadOnlyComposable get() = LocalFilesTypography.current.labelSmall
}

@Immutable
object FilesShapes {
    val Pill = CircleShape
    val StorageCard = RoundedCornerShape(28.dp)
    val SheetTop = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val ListCard = RoundedCornerShape(26.dp)
    val VaultCard = RoundedCornerShape(24.dp)
    val EmptyIcon = RoundedCornerShape(24.dp)
    val CategoryTile = RoundedCornerShape(22.dp)
    val PopupMenu = RoundedCornerShape(22.dp)
    val LocationCard = RoundedCornerShape(18.dp)
    val RecentIconTile = RoundedCornerShape(18.dp)
    val PromptField = RoundedCornerShape(18.dp)
    val FormulaBar = RoundedCornerShape(16.dp)
    val IconTile = RoundedCornerShape(14.dp)
    val PopupItem = RoundedCornerShape(14.dp)
    val SmallIconTile = RoundedCornerShape(12.dp)
}

val LocalFilesColors = staticCompositionLocalOf { LightFilesColors }

object FilesTheme {
    val colors: FilesColorTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalFilesColors.current
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesAppTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentChoice: AccentChoice = AccentChoice.ADAPTIVE,
    fontStyle: AppFontStyle = AppFontStyle.DEFAULT,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val isAmoled = themeMode == ThemeMode.AMOLED

    val context = LocalContext.current
    val systemAdaptiveSeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val sysScheme = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        sysScheme.primary
    } else {
        if (useDark) Color(0xFF8FE3B0) else Color(0xFF1F9D5C)
    }

    val seedColor = if (accentChoice == AccentChoice.ADAPTIVE) {
        systemAdaptiveSeed
    } else {
        accentChoice.resolveColor(useDark)
    }

    var isInitialComposition by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        isInitialComposition = false
    }

    val animSeed = if (isInitialComposition) {
        seedColor
    } else {
        animateColorAsState(seedColor, tween(400), label = "seed").value
    }

    val dynamicScheme = rememberDynamicColorScheme(
        seedColor = animSeed,
        isDark = useDark,
        isAmoled = isAmoled,
        style = PaletteStyle.TonalSpot,
    )

    val targetBg = if (isAmoled) Color.Black else dynamicScheme.background
    val targetSurface = if (isAmoled) {
        dynamicScheme.surfaceContainerHigh.copy(alpha = 0.58f).compositeOver(Color.Black)
    } else {
        dynamicScheme.surfaceContainer
    }
    val targetLine = if (useDark) dynamicScheme.outlineVariant.copy(alpha = 0.90f) else dynamicScheme.outlineVariant
    val targetTrack = dynamicScheme.surfaceContainerHighest
    val targetInk = dynamicScheme.onBackground
    val targetMute = dynamicScheme.onSurfaceVariant
    val targetAccent = when (accentChoice) {
        AccentChoice.RED -> if (useDark) Color(0xFFEF5350) else Color(0xFFD32F2F)
        AccentChoice.ORANGE -> if (useDark) Color(0xFFFF9800) else Color(0xFFEF6C00)
        else -> dynamicScheme.primary
    }
    val targetAccentInk = when (accentChoice) {
        AccentChoice.RED -> Color.White
        AccentChoice.ORANGE -> if (useDark) Color(0xFF261200) else Color.White
        else -> dynamicScheme.onPrimary
    }
    val targetFolderColor = targetAccent
    val targetGlass = if (isAmoled) {
        Color(0xD9101612)
    } else if (useDark) {
        dynamicScheme.surfaceContainer.copy(alpha = 0.78f)
    } else {
        dynamicScheme.surface.copy(alpha = 0.85f)
    }

    val spec = tween<Color>(durationMillis = 300)

    val currentBg = if (isInitialComposition) targetBg else animateColorAsState(targetBg, spec, label = "bg").value
    val currentSurface = if (isInitialComposition) targetSurface else animateColorAsState(targetSurface, spec, label = "surface").value
    val currentInk = if (isInitialComposition) targetInk else animateColorAsState(targetInk, spec, label = "ink").value
    val currentMute = if (isInitialComposition) targetMute else animateColorAsState(targetMute, spec, label = "mute").value
    val currentLine = if (isInitialComposition) targetLine else animateColorAsState(targetLine, spec, label = "line").value
    val currentAccent = if (isInitialComposition) targetAccent else animateColorAsState(targetAccent, spec, label = "accent").value
    val currentAccentInk = if (isInitialComposition) targetAccentInk else animateColorAsState(targetAccentInk, spec, label = "accentInk").value
    val currentSeeAll = if (isInitialComposition) targetAccent else animateColorAsState(targetAccent, spec, label = "seeAll").value
    val currentGlass = if (isInitialComposition) targetGlass else animateColorAsState(targetGlass, spec, label = "glass").value
    val currentTrack = if (isInitialComposition) targetTrack else animateColorAsState(targetTrack, spec, label = "track").value
    val currentFolderColor = if (isInitialComposition) targetFolderColor else animateColorAsState(targetFolderColor, spec, label = "folderColor").value

    val animatedColors = FilesColorTokens(
        isDark = useDark,
        bg = currentBg,
        surface = currentSurface,
        ink = currentInk,
        mute = currentMute,
        line = currentLine,
        accent = currentAccent,
        accentInk = currentAccentInk,
        seeAllAccent = currentSeeAll,
        glass = currentGlass,
        track = currentTrack,
        c1Green = Color(0xFF1F9D5C),
        c2Amber = Color(0xFFE3A23B),
        c3Blue = Color(0xFF4F8FD9),
        c4Red = Color(0xFFD9645A),
        c5Purple = Color(0xFF8A6FD1),
        appsTeal = Color(0xFF3AA6A0),
        rootSlate = Color(0xFF5B6B78),
        archiveNeutral = Color(0xFF6B7A72),
        danger = Color(0xFFE53935),
        viewerDanger = Color(0xFFE53935),
        starGold = Color(0xFFF5C542),
        folderColor = currentFolderColor
    )

    val activeTypography = remember(fontStyle) {
        filesTypographyFor(fontFamilyFor(fontStyle))
    }
    val activeEmphasizedTypography = remember(fontStyle) {
        filesEmphasizedTypographyFor(fontFamilyFor(fontStyle))
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowInsetsControllerCompat(window, view)
            controller.isAppearanceLightStatusBars = !animatedColors.isDark
            controller.isAppearanceLightNavigationBars = !animatedColors.isDark
        }
    }

    CompositionLocalProvider(
        LocalFilesColors provides animatedColors,
        LocalFilesTypography provides activeTypography,
        LocalFilesEmphasizedTypography provides activeEmphasizedTypography,
        LocalFilesMotionScheme provides FilesMotionScheme
    ) {
        MaterialTheme(
            colorScheme = dynamicScheme,
            typography = activeTypography,
            shapes = Shapes(
                extraSmall = FilesShapes.SmallIconTile,
                small = FilesShapes.IconTile,
                medium = FilesShapes.LocationCard,
                large = FilesShapes.CategoryTile,
                extraLarge = FilesShapes.StorageCard
            )
        ) {
            CompositionLocalProvider(
                LocalIndication provides BouncySpringIndication,
                LocalRippleConfiguration provides null,
                content = content
            )
        }
    }
}

val LocalMiniPlayerVisible = staticCompositionLocalOf { false }

val LocalSetSelectionBarVisible = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

val LocalOpenSettings = staticCompositionLocalOf<() -> Unit> { {} }

val LocalMusicPillExpanded = staticCompositionLocalOf { false }

val LocalCreatePillExpanded = staticCompositionLocalOf { false }

val LocalSetCreatePillExpanded = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

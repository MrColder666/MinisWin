package com.openminis.desktop.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.openminis.app.ui.theme.ChatPalette
import com.openminis.app.ui.theme.DarkChatPalette
import com.openminis.app.ui.theme.LocalChatPalette
import com.openminis.app.ui.theme.MinisTheme

/**
 * The desktop's own dark theme: a *layer* over `MinisTheme`, never an edit of it.
 *
 * ## Why this file exists (v0.9.2)
 *
 * `com.openminis.app.ui.theme.Theme.kt` is a **ported upstream file**
 * (`src/desktop/port/upstream-files.txt`): it is Android's palette, copied
 * verbatim, and both platforms share it. Its dark neutrals are the iOS
 * grouped-background ramp — `background = #000000`, cards `#1C1C1E`, elevated
 * `#2C2C2E`:
 *
 *  - #000 is right on an OLED phone held 30 cm away in a dark room (black pixels
 *    are off, and the ramp exists precisely so a 500-nit panel does not crush the
 *    layers together);
 *  - on a desktop it is wrong. A monitor at arm's length keeps its backlight on
 *    at zero input, so #000 reads as *a slab* rather than as "off", the session
 *    list, the chat canvas and the cards all collapse into one value, and a
 *    pure-black terminal next to a pure-black window looks like a hole cut in
 *    the app. That is the "深色模式真的有点丑" report, and it is a *desktop*
 *    problem, so the fix belongs in desktop code.
 *
 * So: [DesktopTheme] wraps [MinisTheme] and, for the dark scheme only, re-maps
 * the **neutral** roles onto the ladder below. Light mode is passed through
 * untouched — no desktop-only opinion is applied to it.
 *
 * ## The ladder (dark)
 *
 * Six steps, each separated by roughly one M3 "tonal step" (~3-5 % relative
 * luminance) so that a card still reads as a card when it sits on a pane, and a
 * pane still reads as a pane against the recessed rail:
 *
 * | role (Material3)                    | value       | what it is on screen                    |
 * |-------------------------------------|-------------|-----------------------------------------|
 * | `surfaceContainerLowest`             | `#0D0E11`   | recessed rail: session list / drawer     |
 * | `background`                        | `#131418`   | the window canvas / chat page            |
 * | `surfaceContainerLow` *(desktop)*    | `#17191E`   | right-hand dock panel                    |
 * | `surface` / `surfaceContainer`      | `#191B20`   | content pane, sheets                     |
 * | `surfaceContainerLow`/`High` (cards)| `#1E2126`   | cards, inputs, chips                     |
 * | `surfaceContainerHighest`           | `#252932`   | raised card / pressed / selected row     |
 *
 * Two things the ladder alone cannot do, so they are added:
 *
 *  - **a 1 dp hairline** (`hairline` = white at 10 %). Two steps of a near-black
 *    ramp are only ~1.14:1 apart — below the ~1.2:1 where an edge starts to read
 *    on a real display — so every card/sheet/panel that sits on another surface
 *    gets a hairline outline (`Modifier.border(1.dp, palette.hairline)`). It is
 *    drawn *inside* the shape, costs no layout, and disappears at a glance in the
 *    light theme because there it is a dark line at the same alpha.
 *  - **`outlineVariant` = white at 12 %**, because upstream's `HorizontalDivider`
 *    and outlined fields read `outlineVariant`/`outline`: mapping those two roles
 *    turns every upstream separator into the same hairline instead of the slate
 *    grey `#38383A` (which on a lifted background looks like a drawn box).
 *
 * ## Contrast, measured (WCAG 2.1, relative luminance)
 *
 * Body text `#E9EBEF`, secondary `#A9AFB9`, tertiary `#8B929C`:
 *
 * | background | body   | secondary | tertiary |
 * |------------|--------|-----------|----------|
 * | `#0D0E11`  | 16.17  | 8.75      | 6.15     |
 * | `#131418`  | 15.42  | 8.34      | 5.86     |
 * | `#17191E`  | 14.73  | 7.97      | 5.60     |
 * | `#191B20`  | 14.43  | 7.81      | 5.49     |
 * | `#1E2126`  | 13.53  | 7.32      | 5.14     |
 * | `#252932`  | 12.20  | 6.60      | 4.64     |
 *
 * Body ≥ 12.2:1 (requirement ≥ 7), secondary ≥ 6.6:1 (requirement ≥ 4.5),
 * tertiary ≥ 4.64:1 — the *lowest* value in the app is still above AA for small
 * text. The hairline is 1.35:1 against a card: an edge, not a line of text.
 *
 * ## Accents are upstream's
 *
 * `primary` stays `#6A94CE` (upstream's desaturated iOS blue, 5.64:1 on a panel
 * and 5.5:1 with `onPrimary` on top) so buttons, links and selection still look
 * like Minis. What *is* desktop-only is [DesktopPalette.accent]: `#7BA4E8`, a
 * half-step cooler and more saturated than `primary` (7.26:1 on the dock panel),
 * taken from iOS `systemBlue` dark (`#5490E4`) rather than from `primary`. It is
 * used only for the desktop's own chrome — the dock's selected tab and focus
 * rings — where the extra chroma separates "where I am" from "what I can press"
 * without recolouring a single upstream control.
 *
 * ## The terminal
 *
 * `terminalBg = #1C2027` — *above* the dock panel (`#17191E`), not below the
 * window. A console inside the dock is a surface with type on it, so it is the
 * one place in the app that is elevated rather than recessed; pure black made it
 * read as a hole, and the dark-grey `#000`-adjacent values made the monospace
 * text fight the surrounding cards. Text on it is `terminalText = #DCE1E8`
 * (13.69:1) and `terminalMuted = #9AA2AC` (7.41:1) for the status row.
 *
 * ## The native title bar
 *
 * The window chrome is Windows' own, so nothing here tries to match it: the
 * content area is a *lifted* near-black (`#131418`) rather than pure black, which
 * means it sits one step below a light title bar and one step above a
 * dark-app-mode one instead of clashing with either. The top 1 dp of the content
 * is not a drawn border for the same reason — the OS already drew one.
 */
@Immutable
data class DesktopPalette(
    val isDark: Boolean,
    /** The window canvas: what the chat page and the shell sit on. */
    val windowBg: Color,
    /** Recessed navigation rail (session list). */
    val railBg: Color,
    /** The right-hand dock's panel. */
    val panelBg: Color,
    /** The dock's tab bar — one step above the panel so it reads as a header. */
    val dockHeaderBg: Color,
    /** A regular content pane / sheet. */
    val surfaceBg: Color,
    /** Cards, inputs, chips. */
    val cardBg: Color,
    /** Raised card, pressed row, selected row. */
    val cardRaisedBg: Color,
    /** The console: elevated, never black. */
    val terminalBg: Color,
    /** 1 dp outline for cards/sheets/panels: white at 10 % (dark) / black at 12 % (light). */
    val hairline: Color,
    /** Stronger edge for a focused or floating surface. */
    val hairlineStrong: Color,
    val bodyText: Color,
    val secondaryText: Color,
    val terminalText: Color,
    val terminalMuted: Color,
    /** Desktop chrome accent: a cooler half-step from upstream's `primary`. */
    val accent: Color,
)

/** Dark: the ladder documented above. */
val DarkDesktopPalette = DesktopPalette(
    isDark = true,
    windowBg = Color(0xFF131418),
    railBg = Color(0xFF0D0E11),
    panelBg = Color(0xFF17191E),
    dockHeaderBg = Color(0xFF1D2026),
    surfaceBg = Color(0xFF191B20),
    cardBg = Color(0xFF1E2126),
    cardRaisedBg = Color(0xFF252932),
    terminalBg = Color(0xFF1C2027),
    hairline = Color(0x1AFFFFFF),
    hairlineStrong = Color(0x2BFFFFFF),
    bodyText = Color(0xFFE9EBEF),
    secondaryText = Color(0xFFA9AFB9),
    terminalText = Color(0xFFDCE1E8),
    terminalMuted = Color(0xFF9AA2AC),
    accent = Color(0xFF7BA4E8),
)

/**
 * Light: *not* a design decision, only the tokens the dock needs to compile.
 * Every value is upstream's light palette (`#F2F2F7` page, `#FFFFFF` card,
 * `#D1D1D6` outline, `#171D1C`/`#3F4947` text), so the desktop in light mode
 * still looks exactly like Android's.
 */
val LightDesktopPalette = DesktopPalette(
    isDark = false,
    windowBg = Color(0xFFF2F2F7),
    railBg = Color(0xFFF2F2F7),
    panelBg = Color(0xFFFFFFFF),
    dockHeaderBg = Color(0xFFF7F7FA),
    surfaceBg = Color(0xFFFFFFFF),
    cardBg = Color(0xFFFFFFFF),
    cardRaisedBg = Color(0xFFF7F7FA),
    terminalBg = Color(0xFFFFFFFF),
    hairline = Color(0x1F000000),
    hairlineStrong = Color(0x33000000),
    bodyText = Color(0xFF171D1C),
    secondaryText = Color(0xFF3F4947),
    terminalText = Color(0xFF171D1C),
    terminalMuted = Color(0xFF3F4947),
    accent = Color(0xFF528AD2),
)

val LocalDesktopPalette = compositionLocalOf { LightDesktopPalette }

/**
 * The dark [ColorScheme]: upstream's, with only the neutrals swapped.
 *
 * Accent roles (`primary`, `secondary`, `tertiary`, `error` and their
 * containers) are copied through untouched — that is what keeps the app looking
 * like Minis rather than like a skin.
 */
private fun desktopDarkScheme(base: ColorScheme): ColorScheme = base.copy(
    background = Color(0xFF131418),
    onBackground = Color(0xFFE9EBEF),
    surface = Color(0xFF191B20),
    onSurface = Color(0xFFE9EBEF),
    surfaceVariant = Color(0xFF1E2126),
    onSurfaceVariant = Color(0xFFA9AFB9),
    surfaceContainerLowest = Color(0xFF0D0E11),
    surfaceContainerLow = Color(0xFF1E2126),
    surfaceContainer = Color(0xFF191B20),
    surfaceContainerHigh = Color(0xFF252932),
    surfaceContainerHighest = Color(0xFF252932),
    // Upstream's #38383A / #899390 read as drawn boxes on a lifted background;
    // a low-alpha white is the same edge at every surface value.
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1FFFFFFF),
    inverseSurface = Color(0xFFE9EBEF),
    inverseOnSurface = Color(0xFF131418),
)

/**
 * The dark [ChatPalette] (the chat screen reads its colours from here, not from
 * MaterialTheme), same treatment: the neutrals move onto the ladder, the text
 * and accent colours stay upstream's.
 *
 * This matters because the chat page used `background` = `#000000` and
 * `codeBlockBg` = `#262626`: on a monitor the message list was the blackest
 * thing on screen, while a fenced code block floated *above* it as a grey slab.
 */
private fun desktopDarkChat(base: ChatPalette): ChatPalette = base.copy(
    background = Color(0xFF131418),
    secondaryBg = Color(0xFF191B20),
    inputBg = Color(0xFF252932),
    inputIconBg = Color(0xFF1E2126),
    inputIconBorder = Color(0x33FFFFFF),
    inputBorder = Color(0x2BFFFFFF),
    toolBg = Color(0xFF1E2126),
    toolBorder = Color(0x1AFFFFFF),
    toolCapsuleBg = Color(0xFF252932),
    separator = Color(0x33FFFFFF),
    codeBlockBg = Color(0xFF1C2027),
    inlineCodeBg = Color(0xFF252932),
    tableBorder = Color(0x1AFFFFFF),
    thumbnailBorder = Color(0x26FFFFFF),
    sheetHeaderBg = Color(0xFF1D2026),
    sheetHeaderBorder = Color(0x33FFFFFF),
    inputShadow = Color(0x66000000),
)

/**
 * The desktop root theme. Drop-in replacement for the `MinisTheme(...)` call the
 * shell used to make: same signature, plus [LocalDesktopPalette] for the parts
 * of the desktop that are not upstream Material surfaces (the dock, the console).
 *
 * Light mode delegates straight to [MinisTheme] and provides the light tokens —
 * no MaterialTheme override, so upstream's light scheme reaches the UI unchanged.
 */
@Composable
fun DesktopTheme(
    darkTheme: Boolean,
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    MinisTheme(darkTheme = darkTheme, fontScale = fontScale) {
        if (darkTheme) {
            MaterialTheme(
                colorScheme = desktopDarkScheme(MaterialTheme.colorScheme),
                shapes = MaterialTheme.shapes,
                typography = MaterialTheme.typography,
            ) {
                CompositionLocalProvider(
                    LocalDesktopPalette provides DarkDesktopPalette,
                    LocalChatPalette provides desktopDarkChat(DarkChatPalette),
                    content = content,
                )
            }
        } else {
            CompositionLocalProvider(LocalDesktopPalette provides LightDesktopPalette, content = content)
        }
    }
}

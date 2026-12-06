package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openminis.app.i18n.Strings

/**
 * Android's `stringResource` on the desktop.
 *
 * The ids come from the generated `com.openminis.app.R`, the text from
 * `com.openminis.app.i18n.Strings`, which picks the table for the language in
 * Settings → Appearance and falls back to English per resource.
 *
 * Each call reads `Strings.revision` — a Compose state — so choosing a different
 * language recomposes exactly the composables that resolve a string. That is how
 * a language change shows up without restarting the app; a value captured in
 * `remember { }` before the change keeps its old text until it is re-created.
 */
@Composable
fun stringResource(id: Int): String = Strings.text(id, Strings.revision)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String =
    Strings.formatted(id, formatArgs, Strings.revision)

@Composable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String =
    Strings.plural(id, count, formatArgs, Strings.revision)

@Composable
fun stringArrayResource(id: Int): Array<String> = emptyArray()

@Composable
fun dimensionResource(id: Int): Dp = 16.dp

@Composable
fun painterResource(id: Int): Painter = androidx.compose.ui.graphics.painter.ColorPainter(androidx.compose.ui.graphics.Color.Transparent)

@Composable
fun getString(id: Int): String = stringResource(id)

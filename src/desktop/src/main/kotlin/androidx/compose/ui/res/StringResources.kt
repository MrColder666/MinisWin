package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openminis.app.R

/**
 * Android's `stringResource` on the desktop. The ids come from the generated
 * `com.openminis.app.R` (built from the upstream res/values/strings.xml), and
 * the default values are the same strings the app ships.
 */
@Composable
fun stringResource(id: Int): String = R.strings[id] ?: ""

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String {
    val raw = R.strings[id] ?: ""
    return runCatching { String.format(raw, *formatArgs) }.getOrDefault(raw)
}

@Composable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String {
    val raw = R.strings[id] ?: ""
    val args: Array<Any?> = arrayOf(count, *formatArgs)
    return runCatching { String.format(raw, *args) }.getOrDefault(raw)
}

@Composable
fun stringArrayResource(id: Int): Array<String> = emptyArray()

@Composable
fun dimensionResource(id: Int): Dp = 16.dp

@Composable
fun painterResource(id: Int): Painter = androidx.compose.ui.graphics.painter.ColorPainter(androidx.compose.ui.graphics.Color.Transparent)

@Composable
fun getString(id: Int): String = stringResource(id)

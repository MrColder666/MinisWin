package sh.calvin.reorderable

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope

/**
 * Stand-in for `sh.calvin.reorderable` (the reorderable-lazy-list library the
 * settings screens drag model groups with). The library only ships Android
 * artifacts, so the desktop build keeps its API — same package, same names, same
 * lambda shape — with drag-and-drop disabled: rows render in list order and the
 * drag handle is an inert modifier.
 *
 * Reordering is still reachable on desktop, just not by dragging: the same rows
 * carry explicit move commands elsewhere in the settings UI, so nothing is lost
 * beyond the gesture.
 */
class ReorderableLazyListState internal constructor()

/** Scope of a [ReorderableItem]'s content; upstream calls `Modifier.draggableHandle()` in it. */
interface ReorderableCollectionItemScope {
    /** No-op on desktop: there is no pointer-driven reorder to start. */
    fun Modifier.draggableHandle(
        enabled: Boolean = true,
        interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
        onDragStarted: (startOffset: Int) -> Unit = {},
        onDragStopped: (endOffset: Int) -> Unit = {},
    ): Modifier = this

    /**
     * The whole-row drag handle: reorderable 2.4.0 lets a row be grabbed anywhere
     * after a long press. No drag starts on the desktop, so this is inert too.
     */
    fun Modifier.longPressDraggableHandle(
        enabled: Boolean = true,
        interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
        onDragStarted: (startOffset: Int) -> Unit = {},
        onDragStopped: (endOffset: Int) -> Unit = {},
    ): Modifier = this
}

private object DesktopReorderableScope : ReorderableCollectionItemScope

/**
 * Desktop keeps the state object so upstream's `rememberReorderableLazyListState(...)`
 * call sites compile; [onMove] is never invoked because no drag can begin.
 */
@Composable
fun rememberReorderableLazyListState(
    lazyListState: LazyListState = rememberLazyListState(),
    onMove: suspend CoroutineScope.(from: LazyListItemInfo, to: LazyListItemInfo) -> Unit,
): ReorderableLazyListState = remember(lazyListState) { ReorderableLazyListState() }

/**
 * Renders [content] unchanged — the upstream body wraps each row so the library can
 * offset it while dragging, which never happens here.
 */
@Composable
fun ReorderableItem(
    state: ReorderableLazyListState,
    key: Any,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable ReorderableCollectionItemScope.(Any) -> Unit,
) {
    // The upstream bodies all write `{ _ -> ... }`: the item scope is accepted and
    // never read, so an opaque value keeps the lambda shape without implementing
    // LazyItemScope on the desktop.
    content(DesktopReorderableScope, Unit)
}

/**
 * The non-lazy equivalent of the library's `ReorderableColumn`: a plain `Column`
 * whose rows are rendered in order. Drag-to-reorder is not implemented on the
 * desktop port, so [onSettle] is never called and `isDragging` is always false —
 * the rendering, which is what the screens rely on, is identical.
 */
@Composable
fun <T> ReorderableColumn(
    list: List<T>,
    modifier: Modifier = Modifier,
    onSettle: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    content: @Composable ReorderableCollectionItemScope.(index: Int, item: T, isDragging: Boolean) -> Unit,
) {
    androidx.compose.foundation.layout.Column(modifier = modifier) {
        list.forEachIndexed { index, item ->
            androidx.compose.runtime.key(item) { content(DesktopReorderableScope, index, item, false) }
        }
    }
}

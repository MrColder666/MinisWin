package android.view

/**
 * `android.view.PointerIcon` on the desktop.
 *
 * Upstream builds a Compose `PointerIcon(...)` from the framework's system icon for
 * the chat/list splitter. Compose Desktop's factory takes a `java.awt.Cursor`
 * (`fun PointerIcon(cursor: Cursor): PointerIcon`), so this stand-in IS a Cursor:
 * the framework type names map onto the AWT cursors that mean the same thing, and
 * the Compose call compiles and shows the right pointer.
 */
open class PointerIcon private constructor(
    val iconType: Int,
    cursorType: Int,
) : java.awt.Cursor(cursorType) {

    companion object {
        const val TYPE_DEFAULT = 0
        const val TYPE_NULL = 0
        const val TYPE_ARROW = 1000
        const val TYPE_CONTEXT_MENU = 1001
        const val TYPE_HAND = 1002
        const val TYPE_HELP = 1003
        const val TYPE_CROSSHAIR = 1004
        const val TYPE_WAIT = 1005
        const val TYPE_TEXT = 1008
        const val TYPE_VERTICAL_TEXT = 1009
        const val TYPE_CELL = 1010
        const val TYPE_HORIZONTAL_DOUBLE_ARROW = 1014
        const val TYPE_VERTICAL_DOUBLE_ARROW = 1015
        const val TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW = 1016
        const val TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW = 1017
        const val TYPE_GRAB = 1020
        const val TYPE_GRABBING = 1021

        private fun cursorFor(type: Int): Int = when (type) {
            TYPE_HAND, TYPE_GRAB, TYPE_GRABBING -> java.awt.Cursor.HAND_CURSOR
            TYPE_TEXT, TYPE_VERTICAL_TEXT, TYPE_CELL -> java.awt.Cursor.TEXT_CURSOR
            TYPE_CROSSHAIR -> java.awt.Cursor.CROSSHAIR_CURSOR
            TYPE_WAIT -> java.awt.Cursor.WAIT_CURSOR
            TYPE_HORIZONTAL_DOUBLE_ARROW -> java.awt.Cursor.E_RESIZE_CURSOR
            TYPE_VERTICAL_DOUBLE_ARROW -> java.awt.Cursor.N_RESIZE_CURSOR
            TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW -> java.awt.Cursor.NW_RESIZE_CURSOR
            TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW -> java.awt.Cursor.NE_RESIZE_CURSOR
            TYPE_HELP, TYPE_CONTEXT_MENU -> java.awt.Cursor.DEFAULT_CURSOR
            else -> java.awt.Cursor.DEFAULT_CURSOR
        }

        /** The window resolves the pointer, so the type is all that is kept. */
        @JvmStatic
        fun getSystemIcon(context: android.content.Context?, type: Int): PointerIcon =
            PointerIcon(type, cursorFor(type))

        @JvmStatic
        fun create(bitmap: android.graphics.Bitmap?, hotSpotX: Float, hotSpotY: Float): PointerIcon =
            PointerIcon(TYPE_ARROW, java.awt.Cursor.DEFAULT_CURSOR)

        @JvmStatic
        fun getDefaultIcon(context: android.content.Context?): PointerIcon =
            PointerIcon(TYPE_ARROW, java.awt.Cursor.DEFAULT_CURSOR)
    }
}

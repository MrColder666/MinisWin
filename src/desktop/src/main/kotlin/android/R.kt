package android

/**
 * `android.R`: the framework's own resource ids.
 *
 * Upstream references a handful of them (`android.R.string.ok`, `android.R.attr.colorBackground`,
 * a couple of drawables) mostly as defaults for dialogs and for `TypedValue` lookups. The ids
 * here are arbitrary but distinct and stable — nothing resolves them against a table, because
 * the desktop dialogs take their labels from `com.openminis.app.R` instead.
 */
object R {

    object string {
        const val ok = 0x0104000a
        const val cancel = 0x01040000
        const val copy = 0x01040001
        const val paste = 0x01040002
        const val cut = 0x01040003
        const val selectAll = 0x01040004
        const val yes = 0x01040013
        const val no = 0x01040014
        const val untitled = 0x0104001f
        const val dialog_alert_title = 0x01040020
    }

    object attr {
        const val colorBackground = 0x01010031
        const val colorForeground = 0x01010030
        const val textColorPrimary = 0x01010036
        const val textSize = 0x01010095
        const val windowBackground = 0x01010054
        const val dialogTheme = 0x010100f4
    }

    object drawable {
        const val ic_dialog_alert = 0x01080027
        const val ic_dialog_info = 0x01080028
        const val ic_menu_copy = 0x01080029
        const val ic_menu_cut = 0x0108002a
        const val ic_menu_paste = 0x0108002b
        const val ic_menu_selectall = 0x0108002c
        const val stat_notify_chat = 0x0108002d
        const val list_selector_background = 0x0108002e
    }

    object color {
        const val background_dark = 0x0106000c
        const val background_light = 0x0106000d
        const val black = 0x0106000b
        const val white = 0x0106000e
        const val transparent = 0x0106000f
    }

    object id {
        const val content = 0x01020002
        const val title = 0x01020003
        const val button1 = 0x01020001
        const val button2 = 0x01020000
        const val button3 = 0x01020004
    }

    object layout {
        const val simple_list_item_1 = 0x01090003
        const val simple_list_item_2 = 0x01090004
    }
}

package com.hrex.rexnative.model

import androidx.annotation.StringRes
import com.hrex.rexnative.R

enum class QuickKey(
    val id: String,
    @StringRes val labelRes: Int,
    val bytes: ByteArray,
) {
    ESC("esc", R.string.key_esc, byteArrayOf(0x1b)),
    TAB("tab", R.string.key_tab, byteArrayOf(0x09)),
    CTRL_C("ctrl_c", R.string.key_ctrl_c, byteArrayOf(0x03)),
    CTRL_D("ctrl_d", R.string.key_ctrl_d, byteArrayOf(0x04)),
    CTRL_Z("ctrl_z", R.string.key_ctrl_z, byteArrayOf(0x1a)),
    CTRL_L("ctrl_l", R.string.key_ctrl_l, byteArrayOf(0x0c)),
    CTRL_R("ctrl_r", R.string.key_ctrl_r, byteArrayOf(0x12)),
    UP("up", R.string.key_up, "\u001b[A".toByteArray()),
    DOWN("down", R.string.key_down, "\u001b[B".toByteArray()),
    RIGHT("right", R.string.key_right, "\u001b[C".toByteArray()),
    LEFT("left", R.string.key_left, "\u001b[D".toByteArray()),
    ENTER("enter", R.string.key_enter, byteArrayOf(0x0d)),
    BACKSPACE("backspace", R.string.key_backspace, byteArrayOf(0x7f)),
    PGUP("pgup", R.string.key_pgup, "\u001b[5~".toByteArray()),
    PGDN("pgdn", R.string.key_pgdn, "\u001b[6~".toByteArray()),
    ;

    companion object {
        val defaultOrder: List<String> = listOf(
            ESC,
            TAB,
            CTRL_C,
            CTRL_D,
            ENTER,
            BACKSPACE,
            UP,
            DOWN,
            LEFT,
            RIGHT,
            CTRL_Z,
            CTRL_L,
            CTRL_R,
            PGUP,
            PGDN,
        ).map { it.id }

        fun ordered(ids: List<String>): List<QuickKey> {
            val byId = entries.associateBy { it.id }
            val seen = LinkedHashSet<String>()
            val result = ArrayList<QuickKey>(entries.size)
            for (id in ids) {
                val key = byId[id] ?: continue
                if (seen.add(id)) result.add(key)
            }
            for (key in entries) {
                if (seen.add(key.id)) result.add(key)
            }
            return result
        }

        fun parse(raw: String?): List<QuickKey> = ordered(
            raw?.split(',')?.filter { it.isNotBlank() } ?: emptyList(),
        )
    }
}

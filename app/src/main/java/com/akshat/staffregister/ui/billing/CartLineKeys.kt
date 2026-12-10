package com.akshat.staffregister.ui.billing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.akshat.staffregister.domain.CartLine

/**
 * Steady list keys for the cart's lines (Phase S2). A line keeps its key while it stays in the
 * cart, so removing one line never makes the rows below it look like new rows (their swipe and
 * glow stay with the right line).
 */
object CartLineKeys {
    /**
     * The keys for [newLines], given the keys [oldKeys] of [oldLines]. A line still in the cart (the
     * same object) keeps its key. When the cart kept its size, a line changed in place (edited, or
     * merged with a second pack of the same item) keeps the key of the line it replaced. Anything
     * else is a new line and gets [newKey].
     */
    fun next(oldLines: List<CartLine>, oldKeys: List<Long>, newLines: List<CartLine>, newKey: () -> Long): List<Long> {
        val used = BooleanArray(oldLines.size)
        val keys = arrayOfNulls<Long>(newLines.size)
        newLines.forEachIndexed { i, line ->
            val j = oldLines.indices.firstOrNull { !used[it] && oldLines[it] === line }
            if (j != null && j < oldKeys.size) {
                used[j] = true
                keys[i] = oldKeys[j]
            }
        }
        if (oldLines.size == newLines.size) {
            newLines.indices.forEach { i ->
                if (keys[i] == null && !used[i] && i < oldKeys.size) {
                    used[i] = true
                    keys[i] = oldKeys[i]
                }
            }
        }
        return keys.map { it ?: newKey() }
    }
}

private class KeyMemory {
    var lines: List<CartLine> = emptyList()
    var keys: List<Long> = emptyList()
    var counter = 0L
}

/** [CartLineKeys] remembered across recompositions of the cart. */
@Composable
fun rememberCartLineKeys(lines: List<CartLine>): List<Long> {
    val memory = remember { KeyMemory() }
    if (memory.lines !== lines) {
        memory.keys = CartLineKeys.next(memory.lines, memory.keys, lines) { memory.counter++ }
        memory.lines = lines
    }
    return memory.keys
}

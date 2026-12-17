package dev.ioncher.launcher.model

/** Sparse slots keep a dropped icon in its chosen cell, including the last empty row. */
object WorkspacePlacement {
    const val EMPTY = "empty:"
    fun place(entries: List<String>, key: String, index: Int): List<String> {
        require(key.isNotBlank() && key != EMPTY && index in 0..4095)
        val result = entries.toMutableList()
        val previous = result.indexOf(key)
        for (i in result.indices) if (result[i] == key) result[i] = EMPTY
        while (result.size <= index) result.add(EMPTY)
        if (previous >= 0) {
            // A move swaps two cells, not every item following the destination.
            result[previous] = result[index]
            result[index] = key
        } else if (result[index] == EMPTY) result[index] = key else {
            // When inserting from the library, consume a nearby hole before growing a page.
            val free = result.indices.filter { result[it] == EMPTY }.minByOrNull { kotlin.math.abs(it - index) }
            if (free != null) result.removeAt(free)
            require(result.size < 4096)
            result.add(index, key)
        }
        while (result.lastOrNull() == EMPTY) result.removeAt(result.lastIndex)
        return result
    }
}

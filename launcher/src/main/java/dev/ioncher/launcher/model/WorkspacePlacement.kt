package dev.ioncher.launcher.model

/** Sparse slots keep a dropped icon in its chosen cell, including the last empty row. */
object WorkspacePlacement {
    const val EMPTY = "empty:"
    fun place(entries: List<String>, key: String, index: Int): List<String> {
        require(key.isNotBlank() && key != EMPTY && index in 0..4095)
        val result = entries.toMutableList()
        for (i in result.indices) if (result[i] == key) result[i] = EMPTY
        while (result.size <= index) result.add(EMPTY)
        if (result[index] == EMPTY) result[index] = key else result.add(index, key)
        while (result.lastOrNull() == EMPTY) result.removeAt(result.lastIndex)
        return result
    }
}

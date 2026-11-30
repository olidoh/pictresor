package de.olidoh.pictresor.data

/** Vorgegebene Rubriken; eigene Rubriken kommen aus den vorhandenen Dokumenten dazu. */
object Categories {
    const val NONE_LABEL = "Ohne Rubrik"

    val defaults = listOf(
        "Kreditkarten",
        "Persönliche Dokumente",
        "Versicherung & Gesundheit",
        "Fahrzeug",
        "Mitgliedskarten",
        "Sonstiges",
    )

    /** Vorgaben zuerst (in fester Reihenfolge), danach eigene Rubriken alphabetisch. */
    fun all(docs: List<Doc>): List<String> {
        val custom = docs.map { it.category.trim() }
            .filter { it.isNotEmpty() && it !in defaults }
            .distinct()
            .sortedBy { it.lowercase() }
        return defaults + custom
    }

    /** Sortierschlüssel für die Gruppierung: Vorgaben in ihrer Reihenfolge, eigene danach, ohne Rubrik zuletzt. */
    fun order(category: String, all: List<String>): Int =
        if (category.isBlank()) Int.MAX_VALUE else all.indexOf(category).let { if (it < 0) all.size else it }

    fun label(category: String) = category.ifBlank { NONE_LABEL }
}

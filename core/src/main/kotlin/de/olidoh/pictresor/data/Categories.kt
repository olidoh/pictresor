package de.olidoh.pictresor.data

/**
 * Rubriken. Solange niemand die Rubriken bearbeitet hat, gelten die Vorgaben; danach die gespeicherte Liste
 * ([Rubrics]). Rubriken, die nur an Dokumenten hängen (z. B. über „Neue Rubrik“ beim Bearbeiten), kommen
 * alphabetisch dahinter.
 */
object Categories {
    const val NONE_LABEL = "Ohne Rubrik"
    const val MAX_LENGTH = 30

    val defaults = listOf(
        "Kreditkarten",
        "Persönliche Dokumente",
        "Versicherung & Gesundheit",
        "Fahrzeug",
        "Mitgliedskarten",
        "Sonstiges",
    )

    /** Gespeicherte bzw. vorgegebene Rubriken in ihrer Reihenfolge, danach weitere aus den Dokumenten. */
    fun all(docs: List<Doc>, rubrics: Rubrics?): List<String> {
        val base = rubrics?.names ?: defaults
        val custom = docs.flatMap { it.categories }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in base }
            .distinct()
            .sortedBy { it.lowercase() }
        return base + custom
    }

    /** Sortierschlüssel für die Gruppierung: Reihenfolge aus [all], ohne Rubrik zuletzt. */
    fun order(category: String, all: List<String>): Int =
        if (category.isBlank()) Int.MAX_VALUE else all.indexOf(category).let { if (it < 0) all.size else it }

    fun label(category: String) = category.ifBlank { NONE_LABEL }

    /** Rubriken eines Dokuments zum Gruppieren; "" steht für „ohne Rubrik“. */
    fun of(doc: Doc): List<String> = doc.categories.ifEmpty { listOf("") }
}

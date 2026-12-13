package com.example.gymtracker

import java.text.Normalizer
import java.util.Locale

/**
 * Exercice répertorié proposé à la création. [name] est la clé française (traduite à l'affichage
 * et à l'enregistrement avec [tr]), [category] le nom d'une entrée de [CATEGORIES].
 */
data class CatalogExercise(val name: String, val category: String, val isBodyweight: Boolean = false) {
    val label: String get() = tr(name)
}

private fun ex(name: String, category: String, isBodyweight: Boolean = false) = CatalogExercise(name, category, isBodyweight)

val EXERCISE_CATALOG: List<CatalogExercise> = listOf(
    // Pecs
    ex(trKey("Développé couché"), "Pecs"),
    ex(trKey("Développé incliné"), "Pecs"),
    ex(trKey("Développé décliné"), "Pecs"),
    ex(trKey("Développé couché haltères"), "Pecs"),
    ex(trKey("Développé incliné haltères"), "Pecs"),
    ex(trKey("Écarté haltères"), "Pecs"),
    ex(trKey("Écarté à la poulie"), "Pecs"),
    ex(trKey("Pec deck"), "Pecs"),
    ex(trKey("Pompes"), "Pecs", isBodyweight = true),
    ex(trKey("Dips"), "Pecs", isBodyweight = true),
    // Dos
    ex(trKey("Tractions"), "Dos", isBodyweight = true),
    ex(trKey("Tractions supination"), "Dos", isBodyweight = true),
    ex(trKey("Tirage vertical"), "Dos"),
    ex(trKey("Tirage horizontal"), "Dos"),
    ex(trKey("Rowing barre"), "Dos"),
    ex(trKey("Rowing haltère"), "Dos"),
    ex(trKey("Rowing T-bar"), "Dos"),
    ex(trKey("Soulevé de terre"), "Dos"),
    ex(trKey("Pull-over à la poulie"), "Dos"),
    ex(trKey("Shrug"), "Dos"),
    // Bras
    ex(trKey("Curl barre"), "Bras"),
    ex(trKey("Curl haltères"), "Bras"),
    ex(trKey("Curl marteau"), "Bras"),
    ex(trKey("Curl pupitre"), "Bras"),
    ex(trKey("Curl à la poulie"), "Bras"),
    ex(trKey("Barre au front"), "Bras"),
    ex(trKey("Extension triceps à la poulie"), "Bras"),
    ex(trKey("Extension triceps au-dessus de la tête"), "Bras"),
    ex(trKey("Développé couché prise serrée"), "Bras"),
    ex(trKey("Dips entre deux bancs"), "Bras", isBodyweight = true),
    // Jambes
    ex(trKey("Squat"), "Jambes"),
    ex(trKey("Squat avant"), "Jambes"),
    ex(trKey("Presse à cuisses"), "Jambes"),
    ex(trKey("Fentes"), "Jambes"),
    ex(trKey("Squat bulgare"), "Jambes"),
    ex(trKey("Soulevé de terre jambes tendues"), "Jambes"),
    ex(trKey("Leg extension"), "Jambes"),
    ex(trKey("Leg curl"), "Jambes"),
    ex(trKey("Hip thrust"), "Jambes"),
    ex(trKey("Mollets debout"), "Jambes"),
    // Épaules
    ex(trKey("Développé militaire"), "Épaules"),
    ex(trKey("Développé haltères assis"), "Épaules"),
    ex(trKey("Développé Arnold"), "Épaules"),
    ex(trKey("Élévations latérales"), "Épaules"),
    ex(trKey("Élévations frontales"), "Épaules"),
    ex(trKey("Oiseau"), "Épaules"),
    ex(trKey("Face pull"), "Épaules"),
    ex(trKey("Rowing menton"), "Épaules"),
    // Abdos
    ex(trKey("Crunch"), "Abdos", isBodyweight = true),
    ex(trKey("Crunch à la poulie"), "Abdos"),
    ex(trKey("Relevés de jambes suspendu"), "Abdos", isBodyweight = true),
    ex(trKey("Gainage"), "Abdos", isBodyweight = true),
    ex(trKey("Roue abdominale"), "Abdos", isBodyweight = true),
    ex(trKey("Russian twist"), "Abdos", isBodyweight = true),
)

/** Texte comparable sans tenir compte de la casse, des accents ni des espaces en trop. */
internal fun catalogSearchKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

/**
 * Exercices du catalogue qui correspondent à [query] (nom affiché ou nom français) et à
 * [category] (toutes si null), triés par catégorie puis par nom affiché.
 */
internal fun filterExerciseCatalog(query: String, category: String?, catalog: List<CatalogExercise> = EXERCISE_CATALOG): List<CatalogExercise> {
    val q = catalogSearchKey(query)
    val order = CATEGORIES.map { it.name }
    return catalog
        .filter { category == null || it.category == category }
        .filter { q.isEmpty() || catalogSearchKey(it.label).contains(q) || catalogSearchKey(it.name).contains(q) }
        .sortedWith(compareBy<CatalogExercise> { order.indexOf(it.category) }.thenBy { catalogSearchKey(it.label) })
}

/**
 * Passages de [text] qui correspondent à [query], avec la même règle que la recherche (casse,
 * accents et ponctuation ignorés) : « elev » trouve « Élév » dans « Élévations latérales ».
 * Chaque caractère de [text] est replié seul, pour que les positions restent celles du texte affiché.
 */
internal fun catalogMatchRanges(text: String, query: String): List<IntRange> {
    val q = catalogSearchKey(query)
    if (q.isEmpty()) return emptyList()
    val folded = buildString(text.length) {
        text.forEach { c -> val k = catalogSearchKey(c.toString()); append(if (k.length == 1) k[0] else ' ') }
    }
    val ranges = mutableListOf<IntRange>()
    var from = 0
    while (true) {
        val i = folded.indexOf(q, from)
        if (i < 0) break
        ranges += i until i + q.length
        from = i + q.length
    }
    return ranges
}

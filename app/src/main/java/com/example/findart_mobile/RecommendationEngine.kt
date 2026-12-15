package com.example.findart_mobile

import kotlin.math.ln
import kotlin.math.sqrt

data class RecommendedExhibition(
    val exhibition: Exhibition,
    val matchPercent: Int
)

object RecommendationEngine {

    private val STOP_WORDS = setOf(
        "i", "w", "na", "z", "do", "o", "od", "po", "za", "dla", "przez", "przy",
        "oraz", "lub", "czy", "jak", "jako", "że", "to", "ten", "ta", "te", "tym",
        "tego", "tej", "tych", "się", "jest", "są", "być", "będzie", "nie", "tak",
        "wystawa", "wystawy", "wystawie", "galeria", "galerii", "wrocław", "wrocławiu",
        "sztuka", "sztuki", "kurator", "kuratorka", "zapraszamy", "otwarcie"
    )

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .replace(Regex("[^a-ząćęłńóśźż0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .map { w -> if (w.length > 5) w.take(5) else w }

    private fun buildDocumentTerms(
        exhibition: Exhibition,
        galleries: List<String>
    ): List<String> = buildList {
        repeat(3) { addAll(tokenize(exhibition.title)) }
        repeat(2) { addAll(tokenize(exhibition.eventType.orEmpty())) }
        addAll(tokenize(galleries.joinToString(" ")))
        addAll(tokenize(exhibition.description.orEmpty()))
    }

    private data class Model(val vectors: Map<Int, Map<String, Double>>)

    private fun buildModel(
        corpus: List<Exhibition>,
        galleryMap: Map<Int, List<String>>
    ): Model {
        val docs = corpus.associate { it.id to buildDocumentTerms(it, galleryMap[it.id].orEmpty()) }
        val df = mutableMapOf<String, Int>()
        docs.values.forEach { terms -> terms.toSet().forEach { df[it] = (df[it] ?: 0) + 1 } }
        val totalDocs = corpus.size.toDouble()

        val vectors = docs.mapValues { (_, terms) ->
            if (terms.isEmpty()) return@mapValues emptyMap()
            val counts = terms.groupingBy { it }.eachCount()
            val maxTf = counts.values.maxOrNull()?.toDouble() ?: 1.0
            counts.mapValues { (term, count) ->
                val tf = 0.5 + 0.5 * (count / maxTf)
                val idf = ln((totalDocs + 1.0) / ((df[term] ?: 1) + 1.0)) + 1.0
                tf * idf
            }
        }
        return Model(vectors)
    }

    private fun Model.similarity(a: Int, b: Int): Double {
        val v1 = vectors[a] ?: return 0.0
        val v2 = vectors[b] ?: return 0.0
        if (v1.isEmpty() || v2.isEmpty()) return 0.0
        var dot = 0.0
        for ((k, w1) in v1) {
            val w2 = v2[k]
            if (w2 != null) dot += w1 * w2
        }
        if (dot == 0.0) return 0.0
        val n1 = sqrt(v1.values.sumOf { it * it })
        val n2 = sqrt(v2.values.sumOf { it * it })
        return if (n1 == 0.0 || n2 == 0.0) 0.0 else dot / (n1 * n2)
    }

    // FIX #2: model ZAWSZE budowany z pełnego allExhibitions (stabilny IDF).
    // onlyIds filtruje tylko KANDYDATÓW do wyświetlenia – po policzeniu podobieństwa.
    // => ta sama para (target, candidate) ma zawsze ten sam % w obu trybach.
    fun getSimilarExhibitions(
        target: Exhibition,
        allExhibitions: List<Exhibition>,
        galleryMap: Map<Int, List<String>>,
        onlyIds: Set<Int>? = null,
        limit: Int = 5,
        minMatchPercent: Int = 12
    ): List<RecommendedExhibition> {
        if (allExhibitions.size < 2) return emptyList()

        // Model z PEŁNEGO korpusu (stały, niezależny od filtra)
        val model = buildModel(allExhibitions, galleryMap)

        // Kandydaci: wszyscy poza targetem + filtr (tylko wyświetlanie)
        val candidates = allExhibitions.filter {
            it.id != target.id && (onlyIds == null || it.id in onlyIds)
        }
        if (candidates.isEmpty()) return emptyList()

        return candidates
            .map { cand ->
                val sim = model.similarity(target.id, cand.id)
                RecommendedExhibition(cand, (sim * 100).toInt().coerceIn(0, 99))
            }
            .filter { it.matchPercent >= minMatchPercent }
            .sortedByDescending { it.matchPercent }
            .take(limit)
    }

    fun getRecommendationsForVisited(
        visitedExhibitions: List<Exhibition>,
        allExhibitions: List<Exhibition>,
        galleryMap: Map<Int, List<String>>,
        onlyIds: Set<Int>? = null,
        limit: Int = 10,
        minMatchPercent: Int = 15
    ): List<RecommendedExhibition> {
        if (visitedExhibitions.isEmpty()) return emptyList()

        // Model z PEŁNEGO korpusu (stały)
        val model = buildModel(allExhibitions, galleryMap)

        val visitedIds = visitedExhibitions.map { it.id }.toSet()
        val candidates = allExhibitions.filter {
            it.id !in visitedIds && (onlyIds == null || it.id in onlyIds)
        }
        if (candidates.isEmpty()) return emptyList()

        return candidates
            .map { cand ->
                val maxSim = visitedExhibitions.maxOfOrNull { v ->
                    model.similarity(v.id, cand.id)
                } ?: 0.0
                RecommendedExhibition(cand, (maxSim * 100).toInt().coerceIn(0, 99))
            }
            .filter { it.matchPercent >= minMatchPercent }
            .sortedByDescending { it.matchPercent }
            .take(limit)
    }
}
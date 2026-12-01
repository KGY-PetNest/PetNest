package com.example.pet.ui.handbook

import com.example.pet.data.PetKind

enum class MatchReason { Title, Keyword, Symptom, Text }

data class HandbookFilter(
    val query: String = "",
    val category: HandbookCategory? = null,
    val kinds: Set<PetKind> = emptySet(),
    val symptoms: Set<Symptom> = emptySet()
) {
    val isEmpty: Boolean
        get() = query.isBlank() && category == null && kinds.isEmpty() && symptoms.isEmpty()

    val hasFilters: Boolean
        get() = category != null || kinds.isNotEmpty() || symptoms.isNotEmpty()
}

data class HandbookHit(
    val article: HandbookArticle,
    val score: Int,
    val reasons: Set<MatchReason>,
    val matchedSymptoms: List<Symptom>
)

data class HandbookSearchResult(
    val hits: List<HandbookHit>,
    val partial: Boolean
)

object HandbookSearch {

    private const val MIN_TOKEN_LENGTH = 2
    private const val MIN_INDEX_WORD_LENGTH = 3
    private const val MIN_STEM_LENGTH = 4

    private const val PHRASE_IN_TITLE_SCORE = 100
    private const val TITLE_SCORE = 40
    private const val KEYWORD_SCORE = 25
    private const val SYMPTOM_SCORE = 20
    private const val TEXT_SCORE = 5
    private const val SELECTED_SYMPTOM_SCORE = 30
    private const val KEYWORD_PHRASE_SCORE = 60

    private val stopWords = setOf(
        "и", "или", "в", "во", "на", "с", "со", "у", "к", "ко", "по", "от", "до", "для",
        "не", "что", "как", "а", "но", "при", "из", "за", "о", "об", "же", "ли", "мой", "моя", "моего", "моей"
    )

    private val endings = listOf(
        "иями", "ями", "ами", "ого", "его", "ому", "ему", "ыми", "ими", "ией", "иях", "ах", "ях",
        "ой", "ей", "ом", "ем", "ам", "ям", "ою", "ею", "ую", "юю", "ая", "яя", "ое", "ее",
        "ые", "ие", "ый", "ий", "ов", "ев", "ть", "ы", "и", "а", "я", "о", "е", "у", "ю", "ь", "й"
    )

    private val synonymGroups: List<List<String>> = listOf(
        listOf("понос", "диарея", "жидкий"),
        listOf("рвота", "тошнота", "рвёт", "блюёт"),
        listOf("температура", "лихорадка", "жар"),
        listOf("прививка", "вакцина", "вакцинация", "ревакцинация"),
        listOf("лишай", "микроспория", "дерматофития", "грибок"),
        listOf("клещ", "клещи", "иксодовые"),
        listOf("блоха", "блохи", "эктопаразиты"),
        listOf("отравление", "отравился", "яд", "ядовитый", "токсичный", "токсичность"),
        listOf("кошка", "кот", "котёнок", "кошачий", "коты"),
        listOf("собака", "пёс", "щенок", "собачий", "псы"),
        listOf("грызун", "хомяк", "свинка", "кролик", "крыса"),
        listOf("попугай", "птица", "волнистый", "попугайчик"),
        listOf("корм", "еда", "кормление", "питание", "рацион", "кормить"),
        listOf("моча", "мочеиспускание", "писает"),
        listOf("кашель", "чихание", "кашляет", "чихает"),
        listOf("судороги", "припадок", "трясётся", "дрожь", "тремор"),
        listOf("жара", "перегрев", "тепловой", "солнечный"),
        listOf("ожирение", "толстый", "вес", "упитанность", "похудение"),
        listOf("почки", "почечная", "почечный"),
        listOf("укус", "укусила", "укусил", "покусала"),
        listOf("закон", "штраф", "правила", "выгул"),
        listOf("глисты", "гельминты", "черви", "аскариды", "глистогонное"),
        listOf("ухо", "уши", "ушной", "ушная"),
        listOf("зубы", "зуб", "дёсны", "десна", "пасть"),
        listOf("перевозка", "поездка", "путешествие", "самолёт", "поезд"),
        listOf("передержка", "уезжаю", "отпуск", "волонтёр"),
        listOf("хромота", "хромает", "хромать"),
        listOf("глаз", "глаза", "конъюнктивит"),
        listOf("когти", "коготь"),
        listOf("салют", "фейерверк", "петарды", "гроза", "шум"),
        listOf("потерялся", "пропал", "сбежал", "убежал", "потеряшка"),
        listOf("купать", "мыть", "купание", "мытьё", "шампунь"),
        listOf("сердце", "сердечный", "сердечная", "кардиомиопатия"),
        listOf("таблетка", "таблетки", "лекарство", "пилюля"),
        listOf("агрессия", "кусается", "рычит", "нападает")
    ).map { group -> group.map(::normalize) }

    private class IndexedArticle(
        val article: HandbookArticle,
        val title: String,
        val titleWords: List<String>,
        val keywordWords: List<String>,
        val keywordPhrases: List<List<String>>,
        val symptomWords: Map<Symptom, List<String>>,
        val textWords: List<String>
    )

    private val order: Map<String, Int> by lazy {
        HandbookContent.articles.withIndex().associate { (position, article) -> article.id to position }
    }

    private val index: List<IndexedArticle> by lazy {
        HandbookContent.articles.map { article ->
            val body = buildString {
                append(article.summary).append(' ')
                article.urgent?.let { append(it).append(' ') }
                article.sections.forEach { section ->
                    append(section.title).append(' ')
                    section.blocks.forEach { block ->
                        when (block) {
                            is ArticleBlock.Paragraph -> append(block.text)
                            is ArticleBlock.Bullets -> block.items.forEach { append(it).append(' ') }
                            is ArticleBlock.Steps -> block.items.forEach { append(it).append(' ') }
                            is ArticleBlock.Note -> append(block.text)
                        }
                        append(' ')
                    }
                }
            }
            IndexedArticle(
                article = article,
                title = normalize(article.title),
                titleWords = words(article.title),
                keywordWords = article.keywords.flatMap(::words),
                keywordPhrases = article.keywords.map(::words).filter { it.size > 1 },
                symptomWords = article.symptoms.associateWith { symptom ->
                    (listOf(symptom.label) + symptom.synonyms).flatMap(::words)
                },
                textWords = words(body).distinct()
            )
        }
    }

    fun normalize(text: String): String =
        text.lowercase()
            .replace('ё', 'е')
            .replace(Regex("[^a-zа-я0-9]+"), " ")
            .trim()

    private fun words(text: String): List<String> =
        normalize(text).split(' ')
            .filter { it.length >= MIN_INDEX_WORD_LENGTH }
            .map(::stem)

    fun stem(word: String): String {
        if (word.length <= MIN_STEM_LENGTH) return word
        for (ending in endings) {
            if (word.endsWith(ending) && word.length - ending.length >= MIN_STEM_LENGTH) {
                return word.dropLast(ending.length)
            }
        }
        return word
    }

    private fun matches(indexWord: String, token: String): Boolean =
        indexWord.startsWith(token) || (indexWord.length >= MIN_STEM_LENGTH && token.startsWith(indexWord))

    private fun tokens(query: String): List<String> {
        val raw = normalize(query).split(' ').filter { it.isNotEmpty() }
        val meaningful = raw.filter { it.length >= MIN_TOKEN_LENGTH && it !in stopWords }
        return (meaningful.ifEmpty { raw }).map(::stem).distinct()
    }

    private fun alternatives(token: String): List<String> {
        val group = synonymGroups.firstOrNull { group ->
            group.any { word -> stem(word) == token || word == token }
        } ?: synonymGroups.firstOrNull { group ->
            group.any { word ->
                val stemmed = stem(word)
                token.length >= MIN_STEM_LENGTH && (matches(stemmed, token) || matches(token, stemmed))
            }
        }
        return (listOf(token) + group.orEmpty().map(::stem)).distinct()
    }

    private class TokenMatch(
        val score: Int,
        val reasons: Set<MatchReason>,
        val symptoms: Set<Symptom>
    )

    private fun matchToken(item: IndexedArticle, token: String): TokenMatch? {
        val options = alternatives(token)
        fun any(list: List<String>) = list.any { word -> options.any { matches(word, it) } }

        var score = 0
        val reasons = mutableSetOf<MatchReason>()
        val symptoms = mutableSetOf<Symptom>()

        if (any(item.titleWords)) {
            score += TITLE_SCORE
            reasons += MatchReason.Title
        }
        if (any(item.keywordWords)) {
            score += KEYWORD_SCORE
            reasons += MatchReason.Keyword
        }
        item.symptomWords.forEach { (symptom, words) ->
            if (any(words)) symptoms += symptom
        }
        if (symptoms.isNotEmpty()) {
            score += SYMPTOM_SCORE
            reasons += MatchReason.Symptom
        }
        if (reasons.isEmpty() && any(item.textWords)) {
            score += TEXT_SCORE
            reasons += MatchReason.Text
        }
        return if (score > 0) TokenMatch(score, reasons, symptoms) else null
    }

    fun search(filter: HandbookFilter): HandbookSearchResult {
        val candidates = index.filter { item ->
            val article = item.article
            (filter.category == null || article.category == filter.category) &&
                (filter.kinds.isEmpty() || article.kinds.any { it in filter.kinds }) &&
                (filter.symptoms.isEmpty() || article.symptoms.any { it in filter.symptoms })
        }

        val queryTokens = tokens(filter.query)
        val phrase = normalize(filter.query)

        fun evaluate(requireAll: Boolean): List<HandbookHit> = candidates.mapNotNull { item ->
            val article = item.article
            var score = 0
            val reasons = mutableSetOf<MatchReason>()
            val matchedSymptoms = linkedSetOf<Symptom>()

            if (queryTokens.isNotEmpty()) {
                val matches = queryTokens.map { matchToken(item, it) }
                if (requireAll && matches.any { it == null }) return@mapNotNull null
                if (matches.all { it == null }) return@mapNotNull null
                matches.filterNotNull().forEach { match ->
                    score += match.score
                    reasons += match.reasons
                    matchedSymptoms += match.symptoms
                }
                val wholePhrase = queryTokens.size > 1 && item.keywordPhrases.any { keyword ->
                    queryTokens.all { token -> keyword.any { word -> matches(word, token) } }
                }
                if (wholePhrase) {
                    score += KEYWORD_PHRASE_SCORE
                    reasons += MatchReason.Keyword
                }
                if (phrase.length >= MIN_STEM_LENGTH && item.title.contains(phrase)) {
                    score += PHRASE_IN_TITLE_SCORE
                    reasons += MatchReason.Title
                }
            }

            val selected = article.symptoms.filter { it in filter.symptoms }
            if (selected.isNotEmpty()) {
                score += selected.size * SELECTED_SYMPTOM_SCORE
                reasons += MatchReason.Symptom
                matchedSymptoms += selected
            }

            HandbookHit(
                article = article,
                score = score,
                reasons = reasons,
                matchedSymptoms = article.symptoms.filter { it in matchedSymptoms }
            )
        }

        val ordered: (List<HandbookHit>) -> List<HandbookHit> = { hits ->
            hits.sortedWith(
                compareByDescending<HandbookHit> { it.score }
                    .thenBy { order[it.article.id] ?: Int.MAX_VALUE }
            )
        }

        if (queryTokens.isEmpty()) {
            return HandbookSearchResult(ordered(evaluate(requireAll = true)), partial = false)
        }

        val exact = evaluate(requireAll = true)
        if (exact.isNotEmpty() || queryTokens.size == 1) {
            return HandbookSearchResult(ordered(exact), partial = false)
        }
        return HandbookSearchResult(ordered(evaluate(requireAll = false)), partial = true)
    }
}

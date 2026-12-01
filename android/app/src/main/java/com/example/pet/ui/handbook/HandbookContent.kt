package com.example.pet.ui.handbook

object HandbookContent {

    val articles: List<HandbookArticle> by lazy {
        feedingArticles + moreFeedingArticles + extraFeedingArticles +
            diseaseArticles + moreDiseaseArticles + dogDiseaseArticles + catDiseaseArticles +
            parasiteArticles + skinParasiteArticles +
            preventionArticles + morePreventionArticles +
            careArticles +
            behaviorArticles +
            emergencyArticles + moreEmergencyArticles + safetyArticles +
            keepingArticles + moreKeepingArticles + extraKeepingArticles +
            exoticArticles
    }

    private val byId: Map<String, HandbookArticle> by lazy { articles.associateBy { it.id } }

    fun find(id: String): HandbookArticle? = byId[id]

    fun related(article: HandbookArticle): List<HandbookArticle> = article.related.mapNotNull(byId::get)

    val symptoms: List<Symptom> by lazy {
        Symptom.entries.filter { symptom -> articles.any { symptom in it.symptoms } }
    }
}

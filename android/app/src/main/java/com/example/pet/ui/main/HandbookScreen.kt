package com.example.pet.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import com.example.pet.data.PetKind
import com.example.pet.ui.components.fadeThrough
import com.example.pet.ui.handbook.HandbookArticleContent
import com.example.pet.ui.handbook.HandbookCategory
import com.example.pet.ui.handbook.HandbookContent
import com.example.pet.ui.handbook.HandbookFilter
import com.example.pet.ui.handbook.HandbookListContent
import com.example.pet.ui.handbook.HandbookSearch
import com.example.pet.ui.handbook.Symptom

private const val STACK_SEPARATOR = ","

private inline fun <reified T : Enum<T>> decodeSet(raw: String): Set<T> =
    raw.split(STACK_SEPARATOR)
        .filter { it.isNotEmpty() }
        .mapNotNull { name -> enumValues<T>().firstOrNull { it.name == name } }
        .toSet()

private fun <T : Enum<T>> encodeSet(values: Set<T>): String =
    values.joinToString(STACK_SEPARATOR) { it.name }

@Composable
fun HandbookScreen(
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var openedStack by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf("") }
    var kindsRaw by rememberSaveable { mutableStateOf("") }
    var symptomsRaw by rememberSaveable { mutableStateOf("") }

    val opened = openedStack.split(STACK_SEPARATOR).filter { it.isNotEmpty() }
    val filter = HandbookFilter(
        query = query,
        category = HandbookCategory.entries.firstOrNull { it.name == categoryName },
        kinds = decodeSet<PetKind>(kindsRaw),
        symptoms = decodeSet<Symptom>(symptomsRaw)
    )
    val result = remember(filter) { HandbookSearch.search(filter) }
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current

    val openArticle: (String) -> Unit = { id ->
        focusManager.clearFocus()
        openedStack = (opened + id).joinToString(STACK_SEPARATOR)
    }
    val closeArticle: () -> Unit = {
        openedStack = opened.dropLast(1).joinToString(STACK_SEPARATOR)
    }
    val resetFilters: () -> Unit = {
        categoryName = ""
        kindsRaw = ""
        symptomsRaw = ""
    }

    BackHandler(enabled = opened.isNotEmpty()) { closeArticle() }

    AnimatedContent(
        targetState = opened.lastOrNull(),
        transitionSpec = { fadeThrough() },
        label = "handbookPage",
        modifier = modifier.fillMaxSize()
    ) { articleId ->
        val article = articleId?.let(HandbookContent::find)
        if (article == null) {
            HandbookListContent(
                filter = filter,
                result = result,
                listState = listState,
                onQueryChange = { query = it },
                onCategoryChange = { categoryName = it?.name.orEmpty() },
                onKindsChange = { kindsRaw = encodeSet(it) },
                onSymptomsChange = { symptomsRaw = encodeSet(it) },
                onResetFilters = resetFilters,
                onResetAll = {
                    query = ""
                    resetFilters()
                },
                onOpenArticle = openArticle,
                onBack = onBack
            )
        } else {
            val highlighted = result.hits
                .firstOrNull { it.article.id == article.id }
                ?.matchedSymptoms
                .orEmpty()
                .toSet()
            key(article.id) {
                HandbookArticleContent(
                    article = article,
                    highlighted = highlighted,
                    onBack = closeArticle,
                    onOpenArticle = openArticle
                )
            }
        }
    }
}

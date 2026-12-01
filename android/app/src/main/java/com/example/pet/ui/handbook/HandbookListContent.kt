package com.example.pet.ui.handbook

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pet.R
import com.example.pet.data.PetKind
import com.example.pet.ui.components.AppBottomSheet
import com.example.pet.ui.components.CardContentPadding
import com.example.pet.ui.components.ChoiceMenuItem
import com.example.pet.ui.components.EmptyState
import com.example.pet.ui.components.FilterPill
import com.example.pet.ui.components.FormButtonGap
import com.example.pet.ui.components.FormRules
import com.example.pet.ui.components.IconCircle
import com.example.pet.ui.components.InfoBanner
import com.example.pet.ui.components.ListItemSpacing
import com.example.pet.ui.components.MenuFilterPill
import com.example.pet.ui.components.PrimaryButton
import com.example.pet.ui.components.ScreenBottomGap
import com.example.pet.ui.components.ScreenContentInset
import com.example.pet.ui.components.ScreenHeader
import com.example.pet.ui.components.ScreenHorizontalPadding
import com.example.pet.ui.components.ScreenTextPadding
import com.example.pet.ui.components.ScreenTopGap
import com.example.pet.ui.components.SelectableChips
import com.example.pet.ui.components.SheetBottomGap
import com.example.pet.ui.components.SheetTitle
import com.example.pet.ui.components.SingleLineChips
import com.example.pet.ui.components.bleedHorizontally
import com.example.pet.ui.components.cardSurface
import com.example.pet.ui.components.label
import kotlinx.coroutines.launch

@Composable
internal fun HandbookListContent(
    filter: HandbookFilter,
    result: HandbookSearchResult,
    listState: LazyListState,
    onQueryChange: (String) -> Unit,
    onCategoryChange: (HandbookCategory?) -> Unit,
    onKindsChange: (Set<PetKind>) -> Unit,
    onSymptomsChange: (Set<Symptom>) -> Unit,
    onResetFilters: () -> Unit,
    onResetAll: () -> Unit,
    onOpenArticle: (String) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var symptomSheetOpen by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    if (symptomSheetOpen) {
        SymptomSheet(
            selected = filter.symptoms,
            onSelectedChange = onSymptomsChange,
            onDismiss = { symptomSheetOpen = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ScreenHorizontalPadding)
    ) {
        ScreenHeader(title = stringResource(R.string.text_11_1), onBack = onBack)

        Spacer(Modifier.height(ScreenTopGap))

        HandbookSearchField(
            query = filter.query,
            onQueryChange = onQueryChange,
            onSearch = { focusManager.clearFocus() }
        )

        Spacer(Modifier.height(12.dp))

        HandbookFilters(
            filter = filter,
            onCategoryChange = onCategoryChange,
            onKindsChange = onKindsChange,
            onSymptomsClick = {
                focusManager.clearFocus()
                symptomSheetOpen = true
            },
            onResetFilters = onResetFilters
        )

        Spacer(Modifier.height(ListItemSpacing))

        Crossfade(
            targetState = result.hits.isEmpty(),
            label = "handbookEmpty",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { empty ->
            if (empty) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    EmptyState(
                        icon = Icons.Default.Search,
                        title = "Ничего не нашлось",
                        text = "Попробуйте другое слово или опишите, что происходит с питомцем: " +
                            "например, «рвота», «не ест» или «чешется».",
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = onResetAll) {
                        Text(stringResource(R.string.common_reset))
                    }
                }
            } else {
                HandbookList(
                    filter = filter,
                    result = result,
                    listState = listState,
                    onOpenArticle = {
                        focusManager.clearFocus()
                        onOpenArticle(it)
                    },
                    onResetFilters = onResetFilters
                )
            }
        }
    }
}

@Composable
private fun HandbookSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    OutlinedTextField(
        value = query,
        onValueChange = { onQueryChange(it.take(FormRules.DEFAULT_MAX_LENGTH)) },
        placeholder = {
            Text(
                text = "Название, симптом или ключевое слово",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Очистить поиск")
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun HandbookFilters(
    filter: HandbookFilter,
    onCategoryChange: (HandbookCategory?) -> Unit,
    onKindsChange: (Set<PetKind>) -> Unit,
    onSymptomsClick: () -> Unit,
    onResetFilters: () -> Unit
) {
    var kindsMenuOpen by remember { mutableStateOf(false) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .bleedHorizontally(ScreenHorizontalPadding)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = ScreenHorizontalPadding)
    ) {
        FilterPill(
            text = stringResource(R.string.common_all),
            selected = !filter.hasFilters,
            onClick = onResetFilters
        )

        FilterPill(
            text = if (filter.symptoms.isEmpty()) "По симптомам" else "Симптомы: ${filter.symptoms.size}",
            selected = filter.symptoms.isNotEmpty(),
            leadingIcon = Icons.Default.MonitorHeart,
            onClick = onSymptomsClick
        )

        MenuFilterPill(
            text = when (filter.kinds.size) {
                0 -> "Все животные"
                1 -> stringResource(filter.kinds.first().label)
                else -> "Животные: ${filter.kinds.size}"
            },
            selected = filter.kinds.isNotEmpty(),
            leadingIcon = Icons.Default.Pets,
            expanded = kindsMenuOpen,
            onExpandedChange = { kindsMenuOpen = it }
        ) {
            ChoiceMenuItem(
                text = stringResource(R.string.common_all),
                selected = filter.kinds.isEmpty(),
                onClick = {
                    onKindsChange(emptySet())
                    kindsMenuOpen = false
                }
            )
            PetKind.entries.forEach { kind ->
                ChoiceMenuItem(
                    text = stringResource(kind.label),
                    selected = kind in filter.kinds,
                    onClick = {
                        val updated = if (kind in filter.kinds) filter.kinds - kind else filter.kinds + kind
                        onKindsChange(if (updated.size == PetKind.entries.size) emptySet() else updated)
                    }
                )
            }
        }

        HandbookCategory.entries.forEach { category ->
            FilterPill(
                text = category.title,
                selected = filter.category == category,
                leadingIcon = category.icon,
                onClick = { onCategoryChange(if (filter.category == category) null else category) }
            )
        }
    }
}

@Composable
private fun HandbookList(
    filter: HandbookFilter,
    result: HandbookSearchResult,
    listState: LazyListState,
    onOpenArticle: (String) -> Unit,
    onResetFilters: () -> Unit
) {
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(ListItemSpacing),
        contentPadding = PaddingValues(bottom = ScreenBottomGap),
        modifier = Modifier.fillMaxSize()
    ) {
        if (filter.isEmpty) {
            item(key = "disclaimer") {
                InfoBanner(
                    icon = Icons.Default.Info,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    text = "Статьи помогают разобраться и не пропустить тревожные признаки, но не заменяют " +
                        "осмотр ветеринара. Ищите по названию, ключевым словам или симптомам.",
                    modifier = Modifier.animateItem()
                )
            }
            HandbookCategory.entries.forEach { category ->
                val inCategory = result.hits.filter { it.article.category == category }
                if (inCategory.isNotEmpty()) {
                    item(key = "header-${category.name}") {
                        CategoryHeader(
                            category = category,
                            count = inCategory.size,
                            modifier = Modifier.animateItem()
                        )
                    }
                    items(inCategory, key = { it.article.id }) { hit ->
                        ArticleCard(
                            hit = hit,
                            onClick = { onOpenArticle(hit.article.id) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        } else {
            item(key = "summary") {
                ResultSummary(
                    count = result.hits.size,
                    partial = result.partial,
                    showReset = filter.hasFilters,
                    onResetFilters = onResetFilters,
                    modifier = Modifier.animateItem()
                )
            }
            items(result.hits, key = { it.article.id }) { hit ->
                ArticleCard(
                    hit = hit,
                    onClick = { onOpenArticle(hit.article.id) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun CategoryHeader(
    category: HandbookCategory,
    count: Int,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenContentInset)
            .padding(top = 8.dp)
    ) {
        Icon(
            imageVector = category.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = category.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = articlesCount(count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ResultSummary(
    count: Int,
    partial: Boolean,
    showReset: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenContentInset)
    ) {
        Text(
            text = if (partial) {
                "Точных совпадений нет. Похожие статьи: $count"
            } else {
                "Найдено: ${articlesCount(count)}"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (showReset) {
            TextButton(onClick = onResetFilters) {
                Text("Сбросить фильтры")
            }
        }
    }
}

@Composable
private fun ArticleCard(
    hit: HandbookHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val article = hit.article
    val kindLabels = article.kinds.map { stringResource(it.label) }

    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .fillMaxWidth()
            .cardSurface(onClick = onClick)
            .padding(CardContentPadding)
    ) {
        IconCircle(icon = article.category.icon)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = article.title,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = article.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            SingleLineChips(labels = listOf(article.category.title) + kindLabels)
            if (hit.matchedSymptoms.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Совпадает: " + hit.matchedSymptoms.joinToString(", ") { it.label.lowercase() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SymptomSheet(
    selected: Set<Symptom>,
    onSelectedChange: (Set<Symptom>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    fun close() {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismiss()
        }
    }

    AppBottomSheet(sheetState = sheetState, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenTextPadding)
        ) {
            SheetTitle(
                text = "Поиск по симптомам",
                subtitle = "Отметьте всё, что замечаете у питомца. Покажем статьи, где эти признаки " +
                    "встречаются, — сначала те, где совпадений больше."
            )

            SelectableChips(
                items = HandbookContent.symptoms,
                selected = selected,
                label = { it.label },
                onToggle = { symptom ->
                    onSelectedChange(if (symptom in selected) selected - symptom else selected + symptom)
                }
            )

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Совпадение по симптомам — не диагноз. Если питомцу плохо, обратитесь к ветеринару.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start
            )

            Spacer(Modifier.height(FormButtonGap))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(onClick = { onSelectedChange(emptySet()) }) {
                    Text(stringResource(R.string.common_reset))
                }
                PrimaryButton(
                    text = if (selected.isEmpty()) {
                        stringResource(R.string.common_done)
                    } else {
                        "Показать статьи"
                    },
                    onClick = { close() },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(SheetBottomGap))
        }
    }
}

internal fun articlesCount(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "статей"
        mod10 == 1 -> "статья"
        mod10 in 2..4 -> "статьи"
        else -> "статей"
    }
    return "$count $word"
}

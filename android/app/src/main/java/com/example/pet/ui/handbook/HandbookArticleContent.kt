package com.example.pet.ui.handbook

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pet.ui.components.CardContentPadding
import com.example.pet.ui.components.IconCircle
import com.example.pet.ui.components.InfoBanner
import com.example.pet.ui.components.ListItemSpacing
import com.example.pet.ui.components.ScreenBottomGap
import com.example.pet.ui.components.ScreenHeader
import com.example.pet.ui.components.ScreenHorizontalPadding
import com.example.pet.ui.components.ScreenSection
import com.example.pet.ui.components.ScreenTopGap
import com.example.pet.ui.components.TagChip
import com.example.pet.ui.components.cardSurface
import com.example.pet.ui.components.label
import com.example.pet.ui.theme.extraColors

private val BlockGap = 12.dp
private val ListRowGap = 8.dp

@Composable
internal fun HandbookArticleContent(
    article: HandbookArticle,
    highlighted: Set<Symptom>,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val related = HandbookContent.related(article)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ScreenHorizontalPadding)
    ) {
        ScreenHeader(title = article.category.title, onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(ScreenTopGap))

            ArticleTags(article)

            Spacer(Modifier.height(12.dp))

            Text(
                text = article.title,
                style = MaterialTheme.typography.headlineSmall
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = article.summary,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            article.urgent?.let { urgent ->
                Spacer(Modifier.height(16.dp))
                InfoBanner(
                    icon = Icons.Default.LocalHospital,
                    containerColor = MaterialTheme.extraColors.warningContainer,
                    contentColor = MaterialTheme.extraColors.warning,
                    title = "Важно",
                    text = urgent
                )
            }

            if (article.symptoms.isNotEmpty()) {
                ScreenSection(title = "Признаки") {
                    SymptomChips(symptoms = article.symptoms, highlighted = highlighted)
                }
            }

            article.sections.forEach { section ->
                ScreenSection(title = section.title) {
                    Column(verticalArrangement = Arrangement.spacedBy(BlockGap)) {
                        section.blocks.forEach { block -> ArticleBlockView(block) }
                    }
                }
            }

            if (related.isNotEmpty()) {
                ScreenSection(title = "Читайте также") {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemSpacing)) {
                        related.forEach { item ->
                            RelatedArticleCard(article = item, onClick = { onOpenArticle(item.id) })
                        }
                    }
                }
            }

            ScreenSection(title = "Источники") {
                Column(verticalArrangement = Arrangement.spacedBy(ListRowGap)) {
                    article.sources.forEach { source -> SourceCard(source) }
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Материалы справочника носят ознакомительный характер и не заменяют осмотр и " +
                    "консультацию ветеринарного врача.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(ScreenBottomGap))
        }
    }
}

@Composable
private fun ArticleTags(article: HandbookArticle) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TagChip(text = article.category.title)
        article.kinds.forEach { kind ->
            TagChip(text = stringResource(kind.label))
        }
        if (article.zoonosis) {
            TagChip(
                text = "Опасно и для человека",
                containerColor = MaterialTheme.extraColors.warningContainer,
                contentColor = MaterialTheme.extraColors.warning
            )
        }
    }
}

@Composable
private fun SymptomChips(symptoms: List<Symptom>, highlighted: Set<Symptom>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        symptoms.forEach { symptom ->
            if (symptom in highlighted) {
                TagChip(
                    text = symptom.label,
                    large = true,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                TagChip(text = symptom.label, large = true)
            }
        }
    }
}

@Composable
private fun ArticleBlockView(block: ArticleBlock) {
    when (block) {
        is ArticleBlock.Paragraph -> Text(
            text = block.text,
            style = MaterialTheme.typography.bodyLarge
        )

        is ArticleBlock.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(ListRowGap)) {
            block.items.forEach { item ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = 9.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = item,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        is ArticleBlock.Steps -> Column(verticalArrangement = Arrangement.spacedBy(ListRowGap)) {
            block.items.forEachIndexed { index, item ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = item,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        is ArticleBlock.Note -> when (block.tone) {
            NoteTone.Info -> InfoBanner(
                icon = Icons.Default.Info,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.primary,
                text = block.text
            )

            NoteTone.Warning -> InfoBanner(
                icon = Icons.Default.Warning,
                containerColor = MaterialTheme.extraColors.warningContainer,
                contentColor = MaterialTheme.extraColors.warning,
                text = block.text
            )
        }
    }
}

@Composable
private fun RelatedArticleCard(article: HandbookArticle, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .cardSurface(onClick = onClick)
            .padding(CardContentPadding)
    ) {
        IconCircle(icon = article.category.icon)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = article.title,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = article.category.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SourceCard(source: HandbookSource) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val host = Uri.parse(source.url).host?.removePrefix("www.").orEmpty()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .cardSurface(onClick = {
                try {
                    uriHandler.openUri(source.url)
                } catch (e: Exception) {
                    Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
                }
            })
            .padding(CardContentPadding)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = source.publisher,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = source.title,
                style = MaterialTheme.typography.bodyMedium
            )
            if (host.isNotEmpty()) {
                Text(
                    text = host,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = "Открыть источник",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

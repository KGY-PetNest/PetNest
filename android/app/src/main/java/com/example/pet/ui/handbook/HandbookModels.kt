package com.example.pet.ui.handbook

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.pet.data.PetKind

enum class HandbookCategory(val title: String, val icon: ImageVector) {
    Feeding("Питание", Icons.Default.Restaurant),
    Diseases("Болезни", Icons.Default.MedicalServices),
    Parasites("Паразиты", Icons.Default.BugReport),
    Prevention("Профилактика", Icons.Default.Vaccines),
    Care("Уход и гигиена", Icons.Default.Shower),
    Behavior("Поведение", Icons.Default.Pets),
    Emergency("Первая помощь", Icons.Default.LocalHospital),
    Keeping("Содержание", Icons.Default.Gavel)
}

enum class Symptom(val label: String, val synonyms: List<String>) {
    Vomiting("Рвота", listOf("рвёт", "тошнит", "тошнота", "срыгивает")),
    Diarrhea("Понос", listOf("диарея", "жидкий стул", "кал с кровью")),
    Fever("Высокая температура", listOf("жар", "лихорадка", "горячий")),
    Lethargy("Вялость, слабость", listOf("апатия", "не играет", "много лежит", "сонливость")),
    NoAppetite("Отказ от еды", listOf("не ест", "плохой аппетит", "потеря аппетита")),
    Thirst("Сильная жажда", listOf("много пьёт", "пьёт воду")),
    FrequentUrination("Частое мочеиспускание", listOf("часто ходит в лоток", "часто писает", "много мочи")),
    NoUrine("Не может помочиться", listOf("тужится", "не писает", "задержка мочи", "моча каплями")),
    DarkUrine("Тёмная или красная моча", listOf("кровь в моче", "бурая моча", "красная моча")),
    Jaundice("Желтушность", listOf("жёлтые глаза", "желтуха", "жёлтые слизистые")),
    PaleGums("Бледные дёсны", listOf("анемия", "бледные слизистые", "белые дёсны")),
    Cough("Кашель, чихание", listOf("чихает", "кашляет", "насморк")),
    Discharge("Выделения из глаз и носа", listOf("гной из глаз", "сопли", "слезятся глаза")),
    HeavyBreathing("Тяжёлое частое дыхание", listOf("одышка", "дышит ртом", "задыхается", "часто дышит")),
    Drooling("Слюнотечение", listOf("слюна", "пена изо рта", "слюни")),
    Seizures("Судороги, дрожь", listOf("трясётся", "тремор", "подёргивания", "припадок")),
    Wobbly("Шаткая походка, паралич", listOf("нарушение координации", "шатается", "паралич", "падает")),
    Behavior("Изменение поведения", listOf("агрессия", "беспокойство", "прячется", "трудно глотать")),
    Bloating("Вздутый живот", listOf("вздутие", "пустые позывы на рвоту", "живот увеличился")),
    BellyPain("Боль в животе", listOf("болит живот", "напряжённый живот")),
    Itching("Зуд", listOf("чешется", "расчёсы", "вылизывается")),
    SkinLesions("Проплешины, шелушение", listOf("лысые пятна", "облысение", "шелушится", "корочки")),
    WeightLoss("Похудение", listOf("худеет", "теряет вес")),
    Dehydration("Обезвоживание", listOf("запавшие глаза", "сухие дёсны")),
    EarProblems("Чешет уши, трясёт головой", listOf("ухо", "уши", "выделения из уха", "запах из ушей", "наклон головы")),
    BadBreath("Запах изо рта", listOf("пахнет изо рта", "зубной камень", "кровоточат дёсны", "зубы")),
    Bleeding("Кровотечения, синяки", listOf("кровь из носа", "кровоподтёки", "кровь изо рта", "рвота с кровью")),
    NoDroppings("Мало помёта или его нет", listOf("не какает", "запор", "нет стула", "мелкий помёт")),
    Lameness("Хромота, скованность", listOf("хромает", "поджимает лапу", "трудно вставать", "не может встать")),
    EyeProblems("Красные глаза, щурится", listOf("трёт глаза", "щурит глаз", "покраснение глаз", "мутный глаз"))
}

enum class NoteTone { Info, Warning }

sealed interface ArticleBlock {
    data class Paragraph(val text: String) : ArticleBlock
    data class Bullets(val items: List<String>) : ArticleBlock
    data class Steps(val items: List<String>) : ArticleBlock
    data class Note(val text: String, val tone: NoteTone) : ArticleBlock
}

data class ArticleSection(
    val title: String,
    val blocks: List<ArticleBlock>
)

data class HandbookSource(
    val publisher: String,
    val title: String,
    val url: String
)

data class HandbookArticle(
    val id: String,
    val title: String,
    val category: HandbookCategory,
    val kinds: List<PetKind>,
    val summary: String,
    val urgent: String?,
    val zoonosis: Boolean,
    val symptoms: List<Symptom>,
    val keywords: List<String>,
    val sections: List<ArticleSection>,
    val sources: List<HandbookSource>,
    val related: List<String>
)

@DslMarker
annotation class HandbookDsl

@HandbookDsl
class SectionBuilder {
    private val blocks = mutableListOf<ArticleBlock>()

    fun p(text: String) {
        blocks += ArticleBlock.Paragraph(text)
    }

    fun bullets(vararg items: String) {
        blocks += ArticleBlock.Bullets(items.toList())
    }

    fun steps(vararg items: String) {
        blocks += ArticleBlock.Steps(items.toList())
    }

    fun note(text: String) {
        blocks += ArticleBlock.Note(text, NoteTone.Info)
    }

    fun warning(text: String) {
        blocks += ArticleBlock.Note(text, NoteTone.Warning)
    }

    fun build(): List<ArticleBlock> = blocks.toList()
}

@HandbookDsl
class ArticleBuilder {
    var summary: String = ""
    var urgent: String? = null
    var zoonosis: Boolean = false
    private val symptoms = mutableListOf<Symptom>()
    private val keywords = mutableListOf<String>()
    private val sections = mutableListOf<ArticleSection>()
    private val sources = mutableListOf<HandbookSource>()
    private val related = mutableListOf<String>()

    fun symptoms(vararg items: Symptom) {
        symptoms.addAll(items)
    }

    fun keywords(vararg items: String) {
        keywords.addAll(items)
    }

    fun section(title: String, content: SectionBuilder.() -> Unit) {
        sections += ArticleSection(title, SectionBuilder().apply(content).build())
    }

    fun source(publisher: String, title: String, url: String) {
        sources += HandbookSource(publisher, title, url)
    }

    fun related(vararg ids: String) {
        related.addAll(ids)
    }

    fun build(
        id: String,
        title: String,
        category: HandbookCategory,
        kinds: List<PetKind>
    ): HandbookArticle {
        require(summary.isNotBlank()) { "Article $id has no summary" }
        require(sources.isNotEmpty()) { "Article $id has no sources" }
        return HandbookArticle(
            id = id,
            title = title,
            category = category,
            kinds = kinds,
            summary = summary,
            urgent = urgent,
            zoonosis = zoonosis,
            symptoms = symptoms.distinct(),
            keywords = keywords.toList(),
            sections = sections.toList(),
            sources = sources.toList(),
            related = related.toList()
        )
    }
}

fun article(
    id: String,
    title: String,
    category: HandbookCategory,
    vararg kinds: PetKind,
    content: ArticleBuilder.() -> Unit
): HandbookArticle = ArticleBuilder().apply(content).build(id, title, category, kinds.toList())

package com.landsofjail.assistant.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.landsofjail.assistant.model.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrTextBox(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

data class OcrRecognition(
    val text: String,
    val boxes: List<OcrTextBox>,
    val imageWidth: Int,
    val imageHeight: Int,
    val homePowerBadgeBackgroundConfirmed: Boolean = false
)

data class LocalOcrExtraction(
    val rawText: String,
    val detectedCategory: String,
    val ocrSnippet: String,
    val power: PowerMetric?,
    val resources: List<ResourceRecord>,
    val heroes: List<HeroRecord>,
    val robots: List<RobotRecord> = emptyList(),
    val uncertainItems: List<UncertainItem>,
    val equipment: List<EquipmentRecord> = emptyList(),
    val resourceStatsRows: List<ResourceStatsRow> = emptyList(),
    val buildingLevels: List<BuildingLevelRecord> = emptyList()
)

object LandsOfJailOcrParser {

    // Reuse a bounded set of ML Kit clients for the lifetime of the app process.
    // Creating one client per capture is expensive; closing a cached client after
    // each image would defeat the cache.
    private val latinRecognizer: TextRecognizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val chineseRecognizer: TextRecognizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val japaneseRecognizer: TextRecognizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizer: TextRecognizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    /**
     * ML Kit may split the VIP label and its level into adjacent text boxes.
     * Rebuild the anchor only when the digit box is immediately right and aligned.
     */
    private fun findHomeVipAnchor(
        boxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): OcrTextBox? {
        if (imageWidth <= 0 || imageHeight <= 0) return null
        val combinedPattern = Regex("""\bVIP\s*\d+\b""", RegexOption.IGNORE_CASE)
        boxes.firstOrNull {
            combinedPattern.containsMatchIn(it.text) &&
                it.left >= 0 && it.left < imageWidth * 0.60f &&
                it.top >= 0 && it.top < imageHeight * 0.30f
        }?.let { return it }

        val labels = boxes.filter {
            it.text.trim().equals("VIP", ignoreCase = true) &&
                it.left >= 0 && it.left < imageWidth * 0.60f &&
                it.top >= 0 && it.top < imageHeight * 0.30f
        }
        val digitPattern = Regex("""^\d{1,2}$""")
        return labels.asSequence().mapNotNull { label ->
            val centerY = (label.top + label.bottom) / 2f
            val labelHeight = (label.bottom - label.top).coerceAtLeast(1)
            boxes.asSequence()
                .filter { digit ->
                    digitPattern.matches(digit.text.trim()) &&
                        digit.left >= label.right &&
                        digit.left - label.right <= maxOf(labelHeight * 1.5f, imageWidth * 0.025f) &&
                        kotlin.math.abs((digit.top + digit.bottom) / 2f - centerY) <=
                            maxOf(labelHeight * 0.75f, imageHeight * 0.008f)
                }
                .minByOrNull { it.left }
                ?.let { digit ->
                    OcrTextBox("VIP" + digit.text.trim(), label.left,
                        minOf(label.top, digit.top), digit.right, maxOf(label.bottom, digit.bottom))
                }
        }.firstOrNull()
    }

    // Le scanner local doit suivre le catalogue complet : une liste codée en dur
    // de quelques héros faisait classer les autres captures comme « autre ».
    private val KNOWN_HEROES = HeroCatalog.entries
        .map { it.nom }
        .distinctBy { it.lowercase() }

    // Variantes de traduction et erreurs OCR fréquentes observées sur les captures FR/EN.
    private val HERO_ALIASES = mapOf(
        "Beary" to listOf("Berry"),
        "Durga" to listOf("Duraga"),
        "Iwakado" to listOf("Iwado", "Iwakad0"),
        "Caesar" to listOf("César", "Ces ar"),
        "Phoenix" to listOf("Phénix", "Phenix"),
        "Whisper" to listOf("Chuchotement"),
        "Veronica" to listOf("Véronique", "Veronique"),
        "Minyeon & Taehun" to listOf("Minyeon et Taehun", "Flameborne"),
        "Ryuichi Ito" to listOf("Ryuichi"),
        "Fran & Pike" to listOf("Fran et Pike"),
        "Mai Shiranui" to listOf("Mai"),
        "Omega Rugal" to listOf("Rugal"),
        "Terry Bogard" to listOf("Terry")
    )

    /**
     * Run all bundled script recognizers against one still image. The game UI can
     * use Latin, Chinese, Japanese or Korean independently of the app language.
     */
    suspend fun recognizeBitmapDetailed(bitmap: Bitmap, context: Context? = null): OcrRecognition {
        val boxes = mutableListOf<OcrTextBox>()
        var homePowerBadgeBackgroundConfirmed = false
        val recognizerFactories: List<() -> TextRecognizer> = listOf(
            { latinRecognizer }, { chineseRecognizer }, { japaneseRecognizer }, { koreanRecognizer }
        )
        for (createRecognizer in recognizerFactories) {
            // A script-specific model failure must not discard successful Latin/CJK output.
            val recognized = runCatching { recognizeWith(createRecognizer(), bitmap) }.getOrDefault(emptyList())
            boxes += recognized
        }

        // Cyrillic is not covered by ML Kit's bundled recognizers. Run the local
        // Russian model only when an application context is supplied and the model exists.
        if (context != null) {
            boxes += RussianTesseractOcr.recognize(context, bitmap)
        }

        // Second pass for small/low-contrast UI text. The original image remains
        // authoritative; enhanced coordinates are mapped back before merging.
        val enhancedBitmap = runCatching {
            OcrImagePreprocessor.enhanceForOcr(bitmap)
        }.getOrNull()
        if (enhancedBitmap != null) {
            try {
                val enhancedBoxes = runCatching {
                    recognizeWith(latinRecognizer, enhancedBitmap)
                }.getOrDefault(emptyList())
                boxes += OcrImagePreprocessor.mapBoxesToOriginal(enhancedBoxes)
            } finally {
                if (!enhancedBitmap.isRecycled) enhancedBitmap.recycle()
            }
        }

        // Dedicated home-power pass: first locate VIP in the normal OCR result,
        // then isolate the blue pill, remove its left-side fist icon, upscale 3x,
        // and threshold white digits to dark ink on a white background.
        val vipAnchor = findHomeVipAnchor(boxes, bitmap.width, bitmap.height)
        if (vipAnchor != null) {
            val badgeCrop = runCatching {
                OcrImagePreprocessor.createHomePowerBadgeCrop(bitmap, vipAnchor)
            }.getOrNull()
            if (badgeCrop != null) {
                homePowerBadgeBackgroundConfirmed = true
                try {
                    val badgeBoxes = runCatching {
                        recognizeWith(latinRecognizer, badgeCrop.bitmap)
                    }.getOrDefault(emptyList())
                    boxes += OcrImagePreprocessor.mapPowerBadgeBoxesToOriginal(badgeBoxes, badgeCrop)
                } finally {
                    if (!badgeCrop.bitmap.isRecycled) badgeCrop.bitmap.recycle()
                }
            }
        }

        val unique = boxes
            .distinctBy { box -> box.text.trim().lowercase() to (box.left / 8 to box.top / 8) }
            .sortedWith(compareBy<OcrTextBox> { it.top }.thenBy { it.left })
        return OcrRecognition(
            text = unique.joinToString("\n") { it.text },
            boxes = unique,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            homePowerBadgeBackgroundConfirmed = homePowerBadgeBackgroundConfirmed
        )
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): String =
        recognizeBitmapDetailed(bitmap).text

    private suspend fun recognizeWith(
        recognizer: TextRecognizer,
        bitmap: Bitmap
    ): List<OcrTextBox> = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val boxes = result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        line.boundingBox?.let { rect ->
                            OcrTextBox(line.text, rect.left, rect.top, rect.right, rect.bottom)
                        }
                    }
                }
                if (cont.isActive) cont.resume(boxes)
            }
            .addOnFailureListener { error ->
                if (cont.isActive) cont.resumeWithException(error)
            }
    }

    /**
     * Sélectionne uniquement la rangée horizontale la plus cohérente de nombres
     * située dans la zone supérieure. Cela évite de confondre les ressources
     * avec des niveaux, compteurs ou nombres provenant d'autres panneaux.
     */
    /**
     * A row with several upper-bar number boxes is likely to contain resource
     * counters. Even when the six-slot layout is incomplete or ambiguous, those
     * numbers must not be reinterpreted as the player's power.
     */
    private fun hasPotentialTopResourceNumberRow(
        boxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): Boolean {
        if (imageWidth <= 0 || imageHeight <= 0) return false
        val candidates = boxes
            .filter { it.top >= 0 && it.top <= (imageHeight * 0.20).toInt() }
            .filter { it.left >= 0 && it.right <= imageWidth }
            .filter { Regex("""^[0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?$""").matches(it.text.trim()) }
        if (candidates.size < 4) return false
        val tolerance = maxOf(18, (imageHeight * 0.025).toInt())
        return candidates.any { anchor ->
            val anchorCenter = (anchor.top + anchor.bottom) / 2
            candidates.count { candidate ->
                kotlin.math.abs(((candidate.top + candidate.bottom) / 2) - anchorCenter) <= tolerance
            } >= 4
        }
    }

    /**
     * Player profile cards show total power beside a fist icon, above Eliminations.
     * This is a separate layout from the home-screen power badge and from the top
     * resource counters. Use the elimination row (or profile metadata below it)
     * as a positional anchor so the elimination amount itself is never selected.
     */
    private fun profilePowerBadgeFromCoordinates(
        boxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): String? {
        if (boxes.isEmpty() || imageWidth <= 0 || imageHeight <= 0) return null
        val powerNumber = Regex(
            """^(?:[0-9]+(?:[.,][0-9]+)?\s*[KMB]|[0-9]{1,3}(?:[\s.,][0-9]{3}){2,3})$""",
            RegexOption.IGNORE_CASE
        )
        // Require profile-specific anchors. A lone "Eliminations" label can occur
        // in other screens and must never turn a nearby quantity into player power.
        val hasPlayerId = boxes.any {
            Regex("""\bID\s*[:#]?\s*[0-9]{5,}""", RegexOption.IGNORE_CASE).containsMatchIn(it.text)
        }
        val hasProfileMetadata = boxes.any {
            Regex("""\b(?:alliance|serveur|server|allianz|alleanza|alianza|ittifak|альянс|сервер|サーバー|同盟|服务器|伺服器|동맹|서버)\b|联盟""", RegexOption.IGNORE_CASE).containsMatchIn(it.text)
        }
        if (!hasPlayerId || !hasProfileMetadata) return null

        // Le nom de la ligne d'éliminations varie selon la langue du jeu.
        // On ne prend que cette ancre dans le panneau profil, jamais un compteur HUD.
        val eliminationBox = boxes.firstOrNull {
            Regex("""(?:[ée]liminations?|eliminazion[ei]|eliminaciones|eliminierungen|eliminasyon(?:lar[ıi])?|убийств[а-яё]*|淘汰|击杀|击杀数|淘汰数|撃破数|キル数|처치|제거)""", RegexOption.IGNORE_CASE).containsMatchIn(it.text)
        } ?: return null
        val anchorY = (eliminationBox.top + eliminationBox.bottom) / 2f
        val minY = anchorY - imageHeight * 0.10f
        return boxes.asSequence()
            .filter { box ->
                val centerY = (box.top + box.bottom) / 2f
                // La puissance doit être entièrement au-dessus de la ligne
                // d'éliminations : un compteur aligné sur cette ligne est exclu.
                box.bottom <= eliminationBox.top &&
                    centerY in minY..anchorY &&
                    box.left >= imageWidth * 0.30f &&
                    box.left <= imageWidth * 0.90f &&
                    box.right <= imageWidth * 0.95f
            }
            .mapNotNull { box ->
                box.text.trim().takeIf(powerNumber::matches)
            }
            .firstOrNull()
    }

    /**
     * Home screen power badge: the number is displayed in the upper-left player
     * badge, separate from the resource counters aligned farther to the right.
     * Require a compact/grouped numeric token in that narrow badge area.
     */
    private fun homePowerBadgeFromCoordinates(
        boxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): String? {
        if (boxes.isEmpty() || imageWidth <= 0 || imageHeight <= 0) return null

        // VIP is the stable HUD anchor: power is the grouped integer immediately
        // to its left, on the same visual row. K/M/B counters are never accepted.
        val groupedInteger = Regex("""^\d{1,3}(?:[.,\s]\d{3})+$""")
        val vip = findHomeVipAnchor(boxes, imageWidth, imageHeight) ?: return null

        return sequenceOf(vip).mapNotNull { vip ->
            val vipCenterY = (vip.top + vip.bottom) / 2f
            val vipHeight = (vip.bottom - vip.top).coerceAtLeast(1)
            boxes.asSequence()
                .filter { candidate ->
                    val centerY = (candidate.top + candidate.bottom) / 2f
                    val candidateText = candidate.text.trim()
                    candidate.right <= vip.left &&
                        candidate.left < imageWidth * 0.55f &&
                        kotlin.math.abs(centerY - vipCenterY) <= maxOf(vipHeight * 0.75f, imageHeight * 0.008f) &&
                        vip.left - candidate.right <= imageWidth * 0.18f &&
                        groupedInteger.matches(candidateText)
                }
                .mapNotNull { candidate ->
                    val value = candidate.text.trim()
                    val digits = value.filter(Char::isDigit)
                    if (digits.length !in 5..12) null else value to parseCompactNumeric(value)
                }
                .filter { it.second != null }
                .maxByOrNull { it.first.filter(Char::isDigit).length }
        }.firstOrNull()?.first
    }

    private fun topResourceNumberBoxes(
        boxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): List<OcrTextBox> {
        if (imageWidth <= 0 || imageHeight <= 0) return emptyList()
        val candidates = boxes
            .filter { it.top >= 0 && it.top <= (imageHeight * 0.20).toInt() }
            .filter { it.left >= 0 && it.right <= imageWidth }
            .filter { Regex("""^[0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?$""").matches(it.text.trim()) }
        if (candidates.size < 4) return emptyList()

        val tolerance = maxOf(18, (imageHeight * 0.025).toInt())
        val bestRow = candidates
            .map { anchor ->
                candidates.filter { candidate ->
                    kotlin.math.abs(
                        ((candidate.top + candidate.bottom) / 2) -
                            ((anchor.top + anchor.bottom) / 2)
                    ) <= tolerance
                }
            }
            .maxByOrNull { it.size }
            .orEmpty()
        val alignedRow = bestRow.distinctBy { it.left to it.text }.sortedBy { it.left }
        // La barre attendue contient six emplacements. S'il en manque ou s'il y en a
        // davantage, l'OCR a probablement mélangé un compteur voisin : ne pas décaler
        // les associations ni enregistrer de faux stocks.
        // Le HUD peut afficher cinq compteurs de ressources sur la rangée principale ;
        // les diamants peuvent être placés sur une rangée distincte. Conserver
        // 4 à 6 valeurs alignées comme observations non classées, jamais comme stocks.
        return alignedRow.takeIf { it.size in 4..6 }.orEmpty()
    }

    /**
     * Analyse OCR locale complète (puissance, QG/Prison, héros, ressources, type d'écran)
     * permettant un affichage immédiat dans l'appli même hors-ligne ou sans backend.
     */
    fun parseLocalOcrText(
        rawText: String,
        textBoxes: List<OcrTextBox> = emptyList(),
        imageWidth: Int = 0,
        imageHeight: Int = 0,
        visualRobotMatches: List<RobotPortraitMatch> = emptyList(),
        homePowerBadgeBackgroundConfirmed: Boolean = false
    ): LocalOcrExtraction {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lowerFull = rawText.lowercase()
        val uncertain = mutableListOf<UncertainItem>()
        val resources = mutableListOf<ResourceRecord>()
        val resourceStatsRows = parseResourceStatsRows(rawText, textBoxes)
        val heroes = mutableListOf<HeroRecord>()
        val robots = mutableListOf<RobotRecord>()
        val equipment = mutableListOf<EquipmentRecord>()
        val seenEquipmentKeys = mutableSetOf<String>()
        val seenRobotKeys = mutableSetOf<String>()
        val knownRobotNames = (RobotCatalog.entries.map { it.name } + listOf("Chat Fantôme", "Hercules Alpha", "Valiant", "Scorpio")).distinct()
        // Un panneau de bâtiment est une frontière : ses niveaux ne décrivent jamais le robot précédent.
        val buildingPanelLabelRegex = Regex(
            """(?:^|\b)(?:forticlad\s+lab|laboratory|laboratoire|laboratorio|лаборатория|kitchen|cuisine|cucina|küche|mutfak|кухня|厨房|キッチン|주방|warehouse|entrep[oô]t|lagerhaus|magazzino|depo|склад|仓库|倉庫|창고|barracks|caserne|kaserne|caserma|kışla|казармы|兵营|兵舎|막사|medical\s+station|infirmary|infirmerie|infermeria|medizinische\s+station|tıbbi\s+istasyon|медпункт|医疗站|医療所|의무실|command\s+center|centre\s+de\s+commandement|centro\s+di\s+comando|kommandozentrum|komuta\s+merkezi|командный\s+центр|指挥中心|司令部|지휘\s*센터|gate|porte|cancello|tor|kapı|ворота|大门|門|관문|warden(?:['’]s)?\s+office|director(?:['’]s)?\s+office|bureau\s+du\s+directeur|büro\s+des\s+direktors|müdür(?:ün)?\s+ofisi|офис\s+начальника|典狱长办公室|ufficio\s+del\s+direttore|实验室|robot\s+center|robot\s+centre|centre\s+robot|centro\s+robot|roboterzentrum|robot\s+merkezi|центр\s+роботов|机器人中心|ロボットセンター|로봇\s*센터|factory|usine|fabbrica|fabrik|fabrika|завод|工厂|工場|공장|yard|cour|cortile|hof|avlu|двор|院子|中庭|마당|cell|cellule|cella|zelle|hücre|камера|牢房|独房|감방|comms|communication\s+center|centro\s+comunicazioni|kommunikationszentrum|iletişim\s+merkezi|центр\s+связи|通讯中心|通信中心|通信センター|통신\s*센터)(?:$|\b)""",
            RegexOption.IGNORE_CASE
        )
        val seenHeroKeys = mutableSetOf<String>()
        val seenResKeys = mutableSetOf<String>()
        var power: PowerMetric? = null
        var wardenLevel: String? = null
        var forticladLabLevel: String? = null

        val powerRegex = Regex("""(?:^|[^\p{L}\p{N}])(?:puissance|power|macht|kampfkraft|potenza|potencia|güç|мощь|comb\.?\s*power|cp|战力|戦力)(?=\s|[:：-]|[0-9])\s*[:：-]?\s*([0-9][0-9\s.,]*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB])?)""", RegexOption.IGNORE_CASE)
        val levelRegex = Regex("""(?:niv\.?|lv\.?|level)\s*([0-9]+)""", RegexOption.IGNORE_CASE)
        // Le niveau du Bureau du directeur peut être affiché avant ou après son nom
        // selon la langue et la disposition de l'écran. Seul un couple libellé + niveau
        // explicite est accepté : un niveau de cuisine/caserne ne devient jamais celui du QG.
        val wardenBuildingNames =
            """(?:\bwarden(?:['’]s)?\s*office\b|\bdirector(?:['’]s)?\s*office\b|\bbureau\s*du\s*directeur\b|\bbüro\s+des\s+direktors\b|\bmüdür(?:ün)?\s+ofisi\b|\bофис\s+начальника\b|典狱长办公室|\bufficio\s+del\s+direttore\b|\bprison\b|\bqg\b|\bhq\b)"""
        val buildingLevelLabels =
            """(?:niv(?:eau)?|lv|lvl|level|livello|stufe|seviye|ур\.?|уровень|等级|レベル|레벨)"""
        val wardenRegex = Regex(
            """(?:(?:$wardenBuildingNames)\s*$buildingLevelLabels\.?\s*[:：#-]?\s*([0-9]{1,2})|\b([0-9]{1,2})\s+(?:$wardenBuildingNames)\b|\b$buildingLevelLabels\.?\s*[:：#-]?\s*([0-9]{1,2})\s+(?:$wardenBuildingNames)\b|\b(?:hq|qg)\s+([0-9]{1,2})\b)""",
            RegexOption.IGNORE_CASE
        )
        // Certains écrans affichent le nom du bâtiment et son niveau sur deux lignes.
        // N'accepter que le niveau explicitement étiqueté sur la ligne immédiatement suivante.
        val explicitBuildingLevelRegex = Regex(
            """$buildingLevelLabels\.?\s*[:：#-]?\s*([0-9]{1,2})""",
            RegexOption.IGNORE_CASE
        )
        val wardenBuildingLabelRegex = Regex(
            wardenBuildingNames,
            RegexOption.IGNORE_CASE
        )
        // Variante française explicite : certains OCR découpent le titre en deux
        // lignes et les frontières Unicode de la regex générique peuvent manquer
        // le libellé complet. On garde une détection littérale normalisée en secours.
        val frenchWardenBuildingLabelRegex = Regex(
            """bureau\s+du\s+directeur""",
            RegexOption.IGNORE_CASE
        )
        // Le laboratoire Forticlad possède son propre niveau : il ne doit jamais
        // être enregistré comme niveau du QG / Bureau du directeur.
        val forticladLabNames =
            """(?:\bforticlad\s+lab\b|\blaboratoire\s+forticlad\b|\blaboratorio\s+forticlad\b|\bforticlad[- ]labor\b|\bforticlad\s+laboratuvar[ıi]\b|\bлаборатория\s+forticlad\b|forticlad\s*实验室)"""
        val forticladLabLabelRegex = Regex(forticladLabNames, RegexOption.IGNORE_CASE)
        val forticladInlineLevelRegex = Regex(
            """(?:(?:$forticladLabNames)\s*$buildingLevelLabels\.?\s*[:：#-]?\s*([0-9]{1,2})|\b$buildingLevelLabels\.?\s*[:：#-]?\s*([0-9]{1,2})\s*(?:$forticladLabNames))""",
            RegexOption.IGNORE_CASE
        )
        // Les coordonnées OCR permettent d'associer chaque titre à son propre niveau,
        // même lorsque plusieurs cartes de bâtiments sont visibles sur la capture.
        // Sans géométrie, on conserve le comportement prudent : un seul bâtiment maximum.
        val buildingAliases = listOf(
            "kitchen" to """(?:kitchen|cuisine|cucina|küche|mutfak|кухня|厨房|キッチン|주방)""",
            "warehouse" to """(?:warehouse|entrep[oô]t|lagerhaus|magazzino|depo|склад|仓库|倉庫|창고)""",
            "barracks" to """(?:barracks|caserne|kaserne|caserma|kışla|казармы|兵营|兵舎|막사)""",
            "infirmary" to """(?:medical\s+station|infirmary|infirmerie|infermeria|medizinische\s+station|tıbbi\s+istasyon|медпункт|医疗站|医療所|의무실)""",
            "command_center" to """(?:command\s+center|centre\s+de\s+commandement|centro\s+di\s+comando|kommandozentrum|komuta\s+merkezi|командный\s+центр|指挥中心|司令部|지휘\s*센터)""",
            "gate" to """(?:gate|porte|cancello|tor|kapı|ворота|大门|門|관문)""",
            "robot_center" to """(?:robot\s+center|centre\s+robot|centro\s+robot|roboterzentrum|robot\s+merkezi|центр\s+роботов|机器人中心|ロボットセンター|로봇\s*센터)""",
            "yard" to """(?:yard|cour|cortile|hof|avlu|двор|院子|中庭|마당)""",
            "cell" to """(?:cell|cellule|cella|zelle|hücre|камера|牢房|独房|감방)""",
            "comms" to """(?:comms|communication\s+center|centro\s+comunicazioni|kommunikationszentrum|iletişim\s+merkezi|центр\s+связи|通讯中心|通信センター|통신\s*센터)""",
            "factory" to """(?:factory|usine|fabbrica|fabrik|fabrika|завод|工厂|工場|공장)"""
        )
        val detectedBuildingAliases = buildingAliases.mapNotNull { (id, pattern) ->
            val regex = Regex("""(?:^|[^\p{L}\p{N}])(?:$pattern)(?:$|[^\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
            if (lines.any(regex::containsMatchIn)) id to regex else null
        }
        val buildingLevels = mutableListOf<BuildingLevelRecord>()
        val hasBuildingGeometry = textBoxes.isNotEmpty() && imageWidth > 0 && imageHeight > 0
        if (hasBuildingGeometry) {
            val levelBoxes = textBoxes.mapNotNull { box ->
                explicitBuildingLevelRegex.find(box.text)?.groupValues?.get(1)?.let { level ->
                    box to level
                }
            }
            val allBuildingTitleBoxes = detectedBuildingAliases.flatMap { (_, regex) ->
                textBoxes.filter { regex.containsMatchIn(it.text) }
            }
            fun associationScore(titleBox: OcrTextBox, levelBox: OcrTextBox): Float? {
                val titleCenterX = (titleBox.left + titleBox.right) / 2f
                val titleCenterY = (titleBox.top + titleBox.bottom) / 2f
                val levelCenterX = (levelBox.left + levelBox.right) / 2f
                val levelCenterY = (levelBox.top + levelBox.bottom) / 2f
                val verticalGap = levelBox.top - titleBox.bottom
                val horizontalDistance = kotlin.math.abs(levelCenterX - titleCenterX)
                val maxVerticalGap = maxOf(140f, imageHeight * 0.12f)
                val maxHorizontalDistance = maxOf(
                    90f,
                    (titleBox.right - titleBox.left + levelBox.right - levelBox.left) * 0.65f
                )
                if (levelCenterY <= titleCenterY || verticalGap < -12 ||
                    verticalGap > maxVerticalGap || horizontalDistance > maxHorizontalDistance
                ) return null
                return verticalGap + horizontalDistance * 1.25f
            }
            detectedBuildingAliases.forEach { (buildingId, buildingRegex) ->
                val titleBoxes = textBoxes.filter { buildingRegex.containsMatchIn(it.text) }
                titleBoxes.forEach { titleBox ->
                    val sameBoxLevel = explicitBuildingLevelRegex.find(titleBox.text)?.groupValues?.get(1)
                    val level = sameBoxLevel ?: levelBoxes
                        .asSequence()
                        .filter { (levelBox, _) -> levelBox != titleBox }
                        .mapNotNull { (levelBox, value) ->
                            val score = associationScore(titleBox, levelBox) ?: return@mapNotNull null
                            val nearestTitles = allBuildingTitleBoxes.mapNotNull { candidateTitle ->
                                associationScore(candidateTitle, levelBox)?.let { candidateTitle to it }
                            }.sortedBy { it.second }
                            val nearest = nearestTitles.firstOrNull() ?: return@mapNotNull null
                            val secondNearestScore = nearestTitles.getOrNull(1)?.second
                            // Si deux titres sont à distance quasi identique, le niveau est ambigu :
                            // ne l'attribuer arbitrairement à aucun des deux bâtiments.
                            if (nearest.first != titleBox ||
                                (secondNearestScore != null && secondNearestScore - nearest.second < 8f)
                            ) null else score to value
                        }
                        .minByOrNull { it.first }
                        ?.second
                    if (level != null && buildingLevels.none { it.id == buildingId }) {
                        val buildingName = buildingId.replace('_', ' ')
                            .replaceFirstChar { it.uppercase() }
                        buildingLevels.add(BuildingLevelRecord(buildingId, buildingName, "Niv. $level"))
                    }
                }
            }
        } else if (detectedBuildingAliases.size == 1) {
            val (buildingId, buildingRegex) = detectedBuildingAliases.single()
            val buildingLineIndex = lines.indexOfFirst(buildingRegex::containsMatchIn)
            if (buildingLineIndex >= 0) {
                val sameLineLevel = explicitBuildingLevelRegex.find(lines[buildingLineIndex])?.groupValues?.get(1)
                val nextLineLevel = lines.getOrNull(buildingLineIndex + 1)
                    ?.let(explicitBuildingLevelRegex::find)?.groupValues?.get(1)
                val level = sameLineLevel ?: nextLineLevel
                if (level != null) {
                    val buildingName = buildingId.replace('_', ' ')
                        .replaceFirstChar { it.uppercase() }
                    buildingLevels.add(BuildingLevelRecord(buildingId, buildingName, "Niv. $level"))
                }
            }
        }

        val resourcePatterns = listOf(
            "Nourriture (Food)" to Regex("""(?<![\p{L}\p{N}])(?:nourriture|food|vivres|nahrung|yiyecek|еда|食物|cibo)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Bois (Wood)" to Regex("""(?<![\p{L}\p{N}])(?:bois|wood|lumber|holz|odun|дерево|木材|legno)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Acier (Steel)" to Regex("""(?<![\p{L}\p{N}])(?:acier|steel|fer|iron|stahl|çelik|сталь|钢材|acciaio)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Essence (Gasoline)" to Regex("""(?<![\p{L}\p{N}])(?:essence|gasoline|fuel|p[ée]trole|benzina|carburante|benzin|бензин|汽油)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Diamants (Gems)" to Regex("""(?<![\p{L}\p{N}])(?:diamanti|diamants?|diamonds?|gemmes?|gems?|diamanten|elmas|алмазы|钻石|宝石)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Argent liquide (Cash)" to Regex("""(?<![\p{L}\p{N}])(?:cash|argent\s+liquide|liquid\s+cash|bargeld|nakit|наличные|现金|contanti)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Carte en or (Gold Card)" to Regex("""(?<![\p{L}\p{N}])(?:carte\s+en\s+or|carta\s+d['’]oro|gold\s+card|golden\s+card|золотая\s+карта|золотую\s+карту|золотой\s+карты)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Endurance (Stamina)" to Regex("""(?<![\p{L}\p{N}])(?:endurance|stamina|ausdauer|resistenza|выносливость|体力)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "EXP d'équipement (Equipment EXP)" to Regex("""(?<![\p{L}\p{N}])(?:exp\s+d['’]équipement|exp\s+equipaggiamento|equipment\s+exp|equipment\s+experience|ausrüstungs-?\s*ep|опыт\s+экипировки|опыт\s+снаряжения)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "XP de héros (Hero XP)" to Regex("""(?<![\p{L}\p{N}])(?:xp\s+de\s+h[ée]ros|(?:xp|exp)\s+eroe|hero\s+xp|hero\s+experience|helden-?\s*ep|опыт\s+героя|опыт\s+героев)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE),
            "Hyperalliage (Hyperalloy)" to Regex("""(?<![\p{L}\p{N}])(?:hyperalliage|hyperalloy|hyperlegierung|iperlega|гиперсплав|超合金)(?=$|\s|[:：\-]|[0-9])\s*[:：\-]?\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)?""", RegexOption.IGNORE_CASE)
        )

        for ((index, line) in lines.withIndex()) {
            forticladInlineLevelRegex.find(line)?.let { match ->
                if (forticladLabLevel == null) {
                    val level = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }
                    forticladLabLevel = level?.let { "Niv. $it" }
                }
            }
            if (forticladLabLevel == null && forticladLabLabelRegex.containsMatchIn(line)) {
                val followingLine = lines.getOrNull(index + 1).orEmpty()
                explicitBuildingLevelRegex.find(followingLine)?.groupValues?.get(1)?.let { level ->
                    forticladLabLevel = "Niv. $level"
                }
            }

            // Une ligne contenant le nom du laboratoire Forticlad ne peut pas
            // servir d'ancre QG, même si le jeu ou l'OCR y ajoute « QG ».
            if (!forticladLabLabelRegex.containsMatchIn(line)) {
                wardenRegex.find(line)?.let { match ->
                    if (wardenLevel == null) {
                        wardenLevel = "Niv. ${match.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()}"
                    }
                }
                if (wardenLevel == null &&
                    (wardenBuildingLabelRegex.containsMatchIn(line) ||
                        frenchWardenBuildingLabelRegex.containsMatchIn(line))
                ) {
                    val followingLine = lines.getOrNull(index + 1).orEmpty()
                    explicitBuildingLevelRegex.find(followingLine)?.groupValues?.get(1)?.let { level ->
                        wardenLevel = "Niv. $level"
                    }
                }
            }

            powerRegex.find(line)?.let { powerMatch ->
                if (power == null) {
                    val valueText = powerMatch.groupValues[1].trim()
                    val numeric = parseCompactNumeric(valueText)
                    // Ne pas créer de puissance si le nombre OCR est invalide :
                    // un objet PowerMetric avec une valeur nulle masquerait une
                    // lecture rejetée et ferait croire qu'une puissance existe.
                    if (numeric != null) {
                        val isAmbiguous = valueText.contains("k", true) || valueText.contains("m", true)
                        power = PowerMetric(
                            puissanceTotaleTexte = valueText,
                            puissanceTotaleNumerique = numeric.toLong(),
                            niveauPrisonOuQG = wardenLevel,
                            incertain = isAmbiguous,
                            raisonIncertitude = if (isAmbiguous) "Abréviation OCR à confirmer" else null
                        )
                    } else {
                        // Une valeur correctement groupée mais supérieure à Long.MAX_VALUE
                        // reste visible comme mesure incertaine, sans conversion numérique.
                        val isGroupedInteger = Regex("""^[0-9]{1,3}(?:[,.][0-9]{3}){2,}$""")
                            .matches(valueText)
                        val digits = valueText.filter(Char::isDigit)
                        val exceedsLongRange = isGroupedInteger &&
                            digits.length >= Long.MAX_VALUE.toString().length &&
                            (digits.length > Long.MAX_VALUE.toString().length ||
                                digits > Long.MAX_VALUE.toString())
                        if (exceedsLongRange) {
                            power = PowerMetric(
                                puissanceTotaleTexte = valueText,
                                puissanceTotaleNumerique = null,
                                niveauPrisonOuQG = wardenLevel,
                                incertain = true,
                                raisonIncertitude = "Valeur supérieure à la plage numérique prise en charge"
                            )
                        }
                    }
                }
            }

            // Ressources nommées
            for ((resLabel, regex) in resourcePatterns) {
                if (seenResKeys.contains(resLabel)) continue
                val match = regex.find(line)
                if (match != null) {
                    // « Fuel » peut désigner la ressource Essence ou le carburant
                    // d'un écran Sandsea. Seul, ce mot ne suffit pas à créer un stock.
                    val isFuelLabel = resLabel == "Essence (Gasoline)" &&
                        Regex("""^fuel\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)
                    val hasSandseaContext = Regex(
                        """\b(sandsea|vessel\s+station|lighthouse|sandmeer|schiffsstation|leuchtturm|kum\s+denizi|gemi\s+istasyonu|deniz\s+feneri|песчаное\s+море|станция\s+судов|маяк)\b|沙海|船只站|灯塔""",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(rawText)
                    val hasOtherResourceLabel = resourcePatterns
                        .filter { it.first != "Essence (Gasoline)" }
                        .any { (_, resourceRegex) -> resourceRegex.containsMatchIn(rawText) }
                    val isAmbiguousFuelOnly = isFuelLabel && (hasSandseaContext || !hasOtherResourceLabel)
                    if (isAmbiguousFuelOnly) continue
                    // Refuser une quantité suivie d'un suffixe inconnu (ex. 12.4Q) :
                    // ne jamais accepter silencieusement le préfixe numérique.
                    if (line.getOrNull(match.range.last + 1)?.isLetterOrDigit() == true) continue
                    val inlineQuantity = match.groupValues.drop(1).firstNotNullOfOrNull { it.takeIf(String::isNotBlank) }?.trim()
                    val nextLineQuantity = (index + 1..minOf(lines.lastIndex, index + 2))
                        .firstNotNullOfOrNull { candidateIndex ->
                            val candidate = lines[candidateIndex]
                            val skippedLinesAreOnlySymbols = (index + 1 until candidateIndex).all { skipped ->
                                lines[skipped].none { it.isLetterOrDigit() }
                            }
                            if (!skippedLinesAreOnlySymbols) null else {
                                Regex("""^\s*([0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?)\s*$""", RegexOption.IGNORE_CASE)
                                    .find(candidate)?.groupValues?.get(1)?.trim()
                            }
                        }
                    val qtyText = inlineQuantity ?: nextLineQuantity ?: continue
                    val numericQuantity = parseCompactNumeric(qtyText) ?: continue
                    seenResKeys.add(resLabel)
                    val isAbbreviated = qtyText.contains(Regex("[kmb]$", RegexOption.IGNORE_CASE))
                    resources.add(
                        ResourceRecord(
                            nom = resLabel,
                            quantiteTexte = qtyText,
                            quantiteNumerique = numericQuantity,
                            incertain = isAbbreviated,
                            raisonIncertitude = if (isAbbreviated) "Valeur OCR locale abrégée" else null
                        )
                    )
                }
            }

            // Robots connus : ne créer une fiche que si le nom exact est lisible.
            for (robotName in knownRobotNames) {
                // Un nom composé peut être coupé entre la ligne courante et la suivante.
                // Ne pas chercher simplement dans les deux lignes concaténées : cela
                // ferait reconnaître le robot suivant dès la ligne de compétence précédente.
                val normalizedCurrentLine = normalizeHeroText(line)
                val normalizedNextLine = normalizeHeroText(lines.getOrNull(index + 1).orEmpty())
                val normalizedRobot = normalizeHeroText(robotName)
                val currentLineAlreadyNamesARobot = knownRobotNames.any { knownName ->
                    " ${normalizedCurrentLine} ".contains(" ${normalizeHeroText(knownName)} ")
                }
                val robotNameParts = normalizedRobot.split(" ").filter { it.isNotBlank() }
                val splitRobotNameAcrossLines = robotNameParts.size >= 2 &&
                    normalizedCurrentLine.trimEnd().endsWith(robotNameParts.first()) &&
                    (normalizedNextLine.trimStart() == robotNameParts.drop(1).joinToString(" ") ||
                        normalizedNextLine.trimStart().startsWith("${robotNameParts.drop(1).joinToString(" ")} "))
                val robotNameMatchesCurrentOrSplitLine =
                    " ${normalizedCurrentLine} ".contains(" $normalizedRobot ") ||
                        (!currentLineAlreadyNamesARobot && splitRobotNameAcrossLines)
                val canonicalRobotName = RobotCatalog.find(robotName)?.name ?: robotName
                val canonicalRobotKey = normalizeHeroText(canonicalRobotName)
                if (robotNameMatchesCurrentOrSplitLine && seenRobotKeys.add(canonicalRobotKey)) {
                    // Ne pas emprunter le niveau ou les statistiques du robot suivant
                    // lorsque plusieurs fiches sont visibles dans le même écran.
                    // La carte robot peut contenir plusieurs lignes descriptives avant ses statistiques.
                    // On cherche les frontières sur une fenêtre plus large, puis on borne le contexte
                    // à douze lignes maximum pour inclure les bonus placés en bas de la fiche,
                    // sans aspirer le reste de l'écran.
                    val contextLimit = minOf(lines.size, index + 12)
                    val boundaryScanEnd = minOf(lines.size, index + 12)
                    val nextRobotIndex = (index + 1 until boundaryScanEnd).firstOrNull { candidateIndex ->
                        val candidateLine = normalizeHeroText(lines[candidateIndex])
                        val followingLine = normalizeHeroText(lines.getOrNull(candidateIndex + 1).orEmpty())
                        knownRobotNames.any { candidateName ->
                            val normalizedName = normalizeHeroText(candidateName)
                            val nameParts = normalizedName.split(" ").filter { it.isNotBlank() }
                            val fullNameOnLine = " ${candidateLine} ".contains(" ${normalizedName} ")
                            val splitNameOnLines = nameParts.size >= 2 &&
                                candidateLine.trimEnd().endsWith(nameParts.first()) &&
                                (followingLine.trimStart() == nameParts.drop(1).joinToString(" ") ||
                                    followingLine.trimStart().startsWith("${nameParts.drop(1).joinToString(" ")} "))
                            fullNameOnLine || splitNameOnLines
                        }
                    }
                    val nextBuildingPanelIndex = (index + 1 until boundaryScanEnd).firstOrNull { candidateIndex ->
                        // ML Kit peut découper un titre de bâtiment sur deux lignes OCR.
                        // Tester aussi la paire adjacente évite que ses statistiques
                        // soient absorbées par la fiche robot qui la précède.
                        val currentBuildingLine = lines[candidateIndex]
                        val followingBuildingLine = lines.getOrNull(candidateIndex + 1).orEmpty()
                        val thirdBuildingLine = lines.getOrNull(candidateIndex + 2).orEmpty()
                        // Certains moteurs OCR découpent un même titre sur trois lignes.
                        // Tester les fenêtres de deux et trois lignes, avec et sans espaces,
                        // sans élargir la recherche au-delà du titre immédiatement suivant.
                        listOf(
                            currentBuildingLine,
                            "$currentBuildingLine $followingBuildingLine",
                            "$currentBuildingLine$followingBuildingLine",
                            "$currentBuildingLine $followingBuildingLine $thirdBuildingLine",
                            "$currentBuildingLine$followingBuildingLine$thirdBuildingLine",
                            "$currentBuildingLine$followingBuildingLine $thirdBuildingLine",
                            "$currentBuildingLine $followingBuildingLine$thirdBuildingLine"
                        ).any(buildingPanelLabelRegex::containsMatchIn)
                    }
                    // Ne jamais emprunter un niveau de bâtiment ou les détails du robot suivant.
                    val contextEnd = listOfNotNull(nextRobotIndex, nextBuildingPanelIndex).minOrNull() ?: contextLimit
                    val contextLines = lines.subList(index, maxOf(index + 1, minOf(contextEnd, contextLimit)))
                    val context = contextLines.joinToString(" ")
                    val level = Regex("""(?:lv\.?|level|niv\.?|niveau|livello|stufe|seviye|ур\.?|уровень|等级|レベル|레벨)\s*[:：]?\s*([0-9]{1,3})""", RegexOption.IGNORE_CASE)
                        .find(context)?.groupValues?.get(1)
                    val powerText = Regex("""(?:power|puissance|potenza|kampfkraft|güç|мощь|сила|战力|戦力|전투력)\s*[:：]?\s*([0-9]+(?:[.,][0-9]+)?\s*%?)""", RegexOption.IGNORE_CASE)
                        .find(context)?.groupValues?.get(1)?.trim().orEmpty()
                    // La rareté n'est enregistrée que si son libellé est explicite
                    // dans la fiche de ce robot. Aucun rang n'est déduit du catalogue.
                    val rarityText = Regex(
                        """(?:rarity|rarete|rarété|seltenheit|nadirlik|редкость|稀有度|レアリティ|희귀도|rarità)\s*[:：]?\s*([\p{L}\p{N}][\p{L}\p{N} +_-]{0,23})""",
                        RegexOption.IGNORE_CASE
                    ).find(contextLines.joinToString("\n"))?.groupValues?.get(1)?.trim()?.trimEnd('.', ',', ';', ':').orEmpty()
                    // La puissance du badge précède directement Pilote ou Compétences du cœur.
                    // On la lit dans le contexte aplati pour rester robuste aux retours OCR.
                    val badgePowerText = contextLines.indices.firstNotNullOfOrNull { lineIndex ->
                        val badgeLine = contextLines[lineIndex]
                        val followingLabel = contextLines.getOrNull(lineIndex + 1).orEmpty()
                        val isSkillLabel = Regex(
                            """(?:pilote|pilot|пилот|飞行员|驾驶员|パイロット|조종사|comp[ée]tences?\s+du\s+c[œo]ur|core\s+skills?|kernfähigkeiten|çekirdek\s+beceriler|навыки\s+ядра|核心技能|コアスキル|코어\s*스킬|abilità\s+del\s+nucleo)""",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(followingLabel)
                        if (!isSkillLabel) {
                            null
                        } else {
                            Regex(
                                """^\s*([0-9]{1,3}(?:[ .][0-9]{3}){1,3})(?:\s*\+\s*[0-9][0-9 .]*)?\s*$"""
                            ).find(badgeLine)?.groupValues?.get(1)?.trim()
                        }
                    }.orEmpty()
                    val resolvedPowerText = powerText.ifBlank { badgePowerText }
                    val labelledBonusText = Regex("""(?:bonus|buff|boost|bonus troop|troop bonus|бонус|加成|奖励|ボーナス|보너스)\s*[:：]?\s*([^,;。]{3,70})""", RegexOption.IGNORE_CASE)
                        .find(context)?.groupValues?.get(1)?.trim().orEmpty()
                    // Les bonus robot peuvent être affichés directement comme ATQ/DÉF des troupes.
                    val shooterBonusLines = Regex(
                        """(?:ATQ|ATK|ATTACK|DÉF|DEF|DEFENSE|ANGRIFF|VERTEIDIGUNG|SALDIRI|SAVUNMA|АТАКА|ЗАЩИТА|攻击|防御|攻撃|공격|방어|ATTACCO|DIFESA)\s*(?:des\s+|der\s+|de\s+|для\s+)?(?:tireurs|shooters|bombardiers|bombers|schützen|nişancılar|bombardıman\s+uçakları|стрелки|бомбардировщики|射手|轰炸机|爆撃機|사수|폭격기|tiratori|bombardieri)\s*[+＋]?\s*\d+(?:[.,]\d+)?\s*%""",
                        RegexOption.IGNORE_CASE
                    ).findAll(context).joinToString(" | ") { it.value.trim() }
                    val bonusText = listOf(labelledBonusText, shooterBonusLines)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" | ")
                    // Les compétences contiennent souvent des virgules : ne pas tronquer
                    // au premier séparateur. Arrêter seulement devant un autre champ identifié.
                    val genericSkillText = Regex("""(?:skills|skill|comp[ée]tence|comp[ée]tences|abilità|abilita|fähigkeit|fähigkeiten|faehigkeit|faehigkeiten|core|beceri|beceriler|навык|навыки|技能|スキル|技術|스킬|기술)\s*[:：]?\s*(.{3,180}?)(?=\s+(?:bonus|buff|boost|power|puissance|potenza|kampfkraft|atk|attack|güç|мощь|сила|战力|戦力|전투力|전투력|lv\.?|level|niv\.?|niveau|livello|stufe|seviye|ур\.?|уровень|等级|レベル|레벨|skill|skills|comp[ée]tence|comp[ée]tences)\s*[:：]|[;。]|$)""", RegexOption.IGNORE_CASE)
                        .find(context)?.groupValues?.get(1)?.trim().orEmpty()
                    // Les robots français affichent parfois deux compétences nommées séparément.
                    // Les conserver toutes les deux sans avaler la puissance ni les bonus.
                    val pilotSkillText = Regex(
                        """(?:pilote|pilota|pilot|пилот|飞行员|驾驶员|パイロット|조종사)\s*(?:(?:niv\.?|niveau|level|lv\.?|livello|stufe|seviye|ур\.?|уровень|等级|レベル|레벨)\s*)?[:：]?\s*\d{1,3}""",
                        RegexOption.IGNORE_CASE
                    ).findAll(context).joinToString(" | ") { it.value.trim() }
                    val coreSkillLabel = """(?:comp[ée]tences?\s+du\s+c[œo]ur|core\s+skills?|kernfähigkeiten|çekirdek\s+beceriler|навыки\s+ядра|核心技能|コアスキル|코어\s*스킬|abilità\s+del\s+nucleo)"""
                    val coreSkillText = listOf(
                        Regex("""$coreSkillLabel\s*(?:(?:niv\.?|niveau|level|lv\.?|livello|stufe|seviye|ур\.?|уровень|等级|レベル|레벨)\s*)?[:：]?\s*\d{1,3}""", RegexOption.IGNORE_CASE)
                            .findAll(context).map { it.value.trim() }.toList(),
                        Regex("""$coreSkillLabel\s*(?:verrouill[ée]e?s?|locked|gesperrt|kilitli|заблокировано|锁定|ロック中|잠김|bloccata|bloccato|bloccate|bloccati)""", RegexOption.IGNORE_CASE)
                            .findAll(context).map { "Compétences du cœur verrouillées" }.toList()
                    ).flatten().distinct().joinToString(" | ")
                    val skillText = listOf(pilotSkillText, coreSkillText)
                        .filter { it.isNotBlank() }
                        .joinToString(" | ")
                        .ifBlank { genericSkillText }
                    val hasDetails = level != null || resolvedPowerText.isNotBlank() || bonusText.isNotBlank() || skillText.isNotBlank()
                    robots.add(RobotRecord(
                        id = canonicalRobotKey.replace(' ', '_'),
                        nom = canonicalRobotName,
                        niveau = level.orEmpty(),
                        rarete = rarityText,
                        bonus = bonusText,
                        competences = skillText,
                        puissance = resolvedPowerText,
                        incertain = !hasDetails || level == null,
                        raisonIncertitude = if (level == null) "Nom du robot reconnu, niveau non lu explicitement" else null,
                        source = "ocr_local"
                    ))
                }
            }

            // Équipements de héros : ne remplir que les valeurs réellement visibles dans l'OCR.
            val equipmentPartLabels = mapOf(
                "Arme" to listOf("weapon", "arme", "waffe", "silah", "оружие", "武器", "arma"),
                "Armure" to listOf("armor", "armour", "armure", "rüstung", "zırh", "броня", "护甲", "armatura"),
                "Casque" to listOf("helmet", "casque", "helm", "miğfer", "шлем", "头盔", "elmo"),
                "Gants" to listOf("glove", "gloves", "gant", "gants", "handschuh", "handschuhe", "eldiven", "перчатка", "перчатки", "手套", "guanto", "guanti"),
                "Bottes" to listOf("boot", "boots", "botte", "bottes", "stiefel", "bot", "сапог", "сапоги", "靴", "stivale", "stivali"),
                "Accessoire" to listOf("accessory", "accessoire", "zubehör", "aksesuar", "аксессуар", "配件", "accessorio")
            )
            // Normalisation Unicode : conserve cyrillique/chinois et ignore les accents OCR.
            val normalizedEquipmentLine = normalizeEquipmentText(line)
            for ((partName, aliases) in equipmentPartLabels) {
                if (aliases.none { alias ->
                        val normalizedAlias = normalizeEquipmentText(alias)
                        normalizedEquipmentLine == normalizedAlias ||
                            Regex(
                                "^" + Regex.escape(normalizedAlias) +
                                    "\\s+(?:\\d{1,3}|(?:lv\\.?|level|niv\\.?|niveau|stufe|seviye|ур\\.?|уровень|等级|livello)\\s*[:+]?\\s*\\d{1,3})$",
                                RegexOption.IGNORE_CASE
                            ).matches(normalizedEquipmentLine)
                    }) continue
                val context = lines.subList(index, minOf(lines.size, index + 4)).joinToString(" ")
                val level = Regex("""(?:lv\.?|level|niv\.?|niveau|stufe|seviye|ур\.?|уровень|等级|livello)\s*[:+]?\s*([0-9]{1,3})""", RegexOption.IGNORE_CASE)
                    .find(context)?.groupValues?.get(1)
                    ?: Regex("""(?:^|\s)\+([0-9]{1,3})(?:\s|$)""").find(context)?.groupValues?.get(1).orEmpty()
                val quality = Regex("""\b(legendary|mythic|epic|rare|common|légendaire|épique|legendär|episch|selten|efsanevi|destansı|nadir|легендарный|эпический|редкий|обычный|传奇|神话|史诗|稀有|leggendario|mitico|epico|raro|comune)\b""", RegexOption.IGNORE_CASE)
                    .find(context)?.value.orEmpty()
                val materialAliases = listOf(
                    "magnet", "aimant", "potential coil", "precision gear", "equipment part",
                    "mıknatıs", "hassas dişli", "potansiyel bobin",
                    "магнит", "магнитная катушка", "прецизионная шестерня", "материал",
                    "磁铁", "精密齿轮", "潜能线圈",
                    "magnete", "ingranaggio di precisione", "bobina potenziale", "componente equipaggiamento"
                )
                val equipmentContextLines = lines.subList(index, minOf(lines.size, index + 4))
                // Les matériaux et leur quantité sont souvent affichés sur deux lignes.
                // Conserver uniquement les quantités explicitement adjacentes à un libellé connu.
                val materials = materialAliases.mapNotNull { alias ->
                    val materialIndex = equipmentContextLines.indexOfFirst {
                        it.contains(alias, ignoreCase = true)
                    }
                    if (materialIndex < 0) null else {
                        val materialLine = equipmentContextLines[materialIndex].trim()
                        val quantityLine = equipmentContextLines.getOrNull(materialIndex + 1)
                            ?.trim()
                            ?.takeIf {
                                Regex("""^(?:x\s*)?[0-9](?:[0-9.,]|\s+(?=[0-9]))*(?:\s*(?:mio|mrd|тыс\.?|млн\.?|млрд\.?|万|亿|만|억|[kmbKMB]))?$""", RegexOption.IGNORE_CASE)
                                    .matches(it)
                            }
                        if (quantityLine.isNullOrBlank()) materialLine.take(80)
                        else "$materialLine: $quantityLine".take(100)
                    }
                }.distinct().take(4).joinToString(" | ")
                val key = (partName + "-" + level.ifBlank { "?" }).lowercase()
                if (seenEquipmentKeys.add(key)) equipment.add(
                    EquipmentRecord(
                        id = key.replace(' ', '_'),
                        piece = partName,
                        niveau = level,
                        qualite = quality,
                        materiaux = materials,
                        texteObserve = context.take(220),
                        incertain = level.isBlank(),
                        raisonIncertitude = if (level.isBlank()) "Pièce repérée, niveau non lu explicitement" else null
                    )
                )
            }

            // Héros connus du jeu détectés dans la ligne
            for (heroName in KNOWN_HEROES) {
                if (matchesHeroName(heroName, line) && !seenHeroKeys.contains(heroName.lowercase())) {
                    // Ne jamais emprunter les étoiles, la rareté ou le niveau du héros suivant.
                    // Les captures OCR présentent souvent plusieurs cartes de héros à la suite.
                    val isAnotherHeroLine: (String) -> Boolean = { candidateLine ->
                        KNOWN_HEROES.any { otherName -> matchesHeroName(otherName, candidateLine) }
                    }
                    val contextLines = lines.subList(index, minOf(lines.size, index + 3))
                        .withIndex()
                        .takeWhile { indexed -> indexed.index == 0 || !isAnotherHeroLine(indexed.value) }
                        .map { it.value }
                    val contextText = contextLines.joinToString(" ")
                    val sameLineLvl = levelRegex.find(line)?.groupValues?.get(1)?.toIntOrNull()
                    val nextLine = lines.getOrNull(index + 1)
                    val nextLineIsAnotherHero = nextLine?.let(isAnotherHeroLine) == true
                    val nextLineLvl = if (nextLineIsAnotherHero) null else nextLine?.let {
                        levelRegex.find(it)?.groupValues?.get(1)?.toIntOrNull()
                    }
                    val lvl = sameLineLvl ?: nextLineLvl
                    // Ne renseigner les étoiles et la rareté que si un libellé/visuel explicite est lu.
                    val starMatch = Regex("""(?:([1-5])\s*(?:étoiles?|stars?)|([1-5])\s*[★☆]|([★☆]{1,5}))""", RegexOption.IGNORE_CASE)
                        .find(contextText)
                    val stars = when {
                        starMatch == null -> null
                        starMatch.groupValues[3].isNotBlank() -> starMatch.groupValues[3].count { it == '★' }.takeIf { it > 0 }?.toString()
                        else -> (starMatch.groupValues[1].ifBlank { starMatch.groupValues[2].ifBlank { starMatch.groupValues[0].filter { it.isDigit() } } })
                    }?.let { "$it/5" }
                    val rarity = Regex("""\b(legendary|mythic|epic|rare|common|légendaire|épique)\b""", RegexOption.IGNORE_CASE)
                        .find(contextText)?.value
                    seenHeroKeys.add(heroName.lowercase())
                    val catalogEntry = HeroCatalog.entries.firstOrNull {
                        it.nom.equals(heroName, ignoreCase = true)
                    }
                    heroes.add(
                        HeroRecord(
                            nom = heroName,
                            niveau = lvl,
                            niveauTexte = if (lvl != null) "Niv. $lvl" else "Niveau non lu",
                            rarete = rarity,
                            etoiles = stars,
                            roleHero = catalogEntry?.usageWarObserve,
                            typeTroupe = catalogEntry?.typeTroupe,
                            categorie = catalogEntry?.rarete,
                            saison = catalogEntry?.saison,
                            imageUrl = catalogEntry?.portraitUrl,
                            avatarUrl = catalogEntry?.portraitUrl,
                            wikiUrl = catalogEntry?.sourceUrl,
                            incertain = lvl == null || stars == null || rarity == null,
                            raisonIncertitude = listOfNotNull(
                                if (lvl == null) "Niveau non lu" else null,
                                if (stars == null) "Étoiles non lues explicitement" else null,
                                if (rarity == null) "Rareté non lue explicitement" else null
                            ).joinToString(" ; ")
                        )
                    )
                }
            }

            // Ne jamais créer un héros à partir d'un nom arbitraire suivi de « Lv ».
            // Les héros valides sont déjà ajoutés par la correspondance stricte au catalogue
            // ci-dessus ; un libellé de bâtiment (« Warehouse Lv 12 ») ne doit pas devenir héros.
        }

        // Les portraits confirmés sont fusionnés après l'OCR, même si aucune ligne de texte n'a été lue.
        // Aucun niveau, bonus ou compétence n'est déduit de l'image.
        for (portrait in visualRobotMatches.filter { it.isConfirmed }) {
            val robotId = portrait.robotId?.trim().orEmpty()
            val displayName = portrait.displayName?.trim().orEmpty()
            if (robotId.isBlank() || displayName.isBlank()) continue
            // seenRobotKeys is keyed by normalized display names from text OCR.
            // Compare the portrait's display name using the same key so a confirmed
            // portrait cannot create a duplicate card when OCR already read its name.
            val key = normalizeHeroText(displayName)
            if (key.isBlank() || !seenRobotKeys.add(key)) continue
            robots.add(
                RobotRecord(
                    id = robotId,
                    nom = displayName,
                    incertain = true,
                    raisonIncertitude = "Identité proposée par comparaison du portrait ; détails à vérifier en jeu",
                    source = "portrait_local"
                )
            )
        }

        // Home screen badge sits left of the top resource counters. This geometric
        // anchor recovers the power value without treating the resource row as power.
        if (power == null && textBoxes.isNotEmpty() && homePowerBadgeBackgroundConfirmed) {
            val homeBadge = homePowerBadgeFromCoordinates(textBoxes, imageWidth, imageHeight)
            val numeric = homeBadge?.let(::parseCompactNumeric)
            if (homeBadge != null && numeric != null) {
                power = PowerMetric(
                    puissanceTotaleTexte = homeBadge,
                    puissanceTotaleNumerique = numeric.toLong(),
                    niveauPrisonOuQG = wardenLevel,
                    incertain = false,
                    raisonIncertitude = null
                )
            } 
        }
        if (power == null && textBoxes.any {
            Regex("""\bVIP\s*\d+\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.text) &&
                it.left < imageWidth * 0.60f && it.top < imageHeight * 0.30f
        }) {
                uncertain.add(UncertainItem(
                    champ = "Puissance",
                    valeurObservee = if (homePowerBadgeBackgroundConfirmed) "Badge VIP visible, nombre non confirmé" else "Badge VIP visible, fond bleu non confirmé",
                    raison = "Le badge de puissance doit être confirmé par son fond bleu et un entier groupé lisible. Aucune valeur incertaine ne remplace la puissance enregistrée."
                ))
        }

        // Player profile-card badge: unlike the home screen, this value is in the
        // right-side profile panel, immediately above the Eliminations row.
        // Coordinates disambiguate it from the elimination count and top resource HUD.
        if (power == null && textBoxes.isNotEmpty()) {
            val profileBadge = profilePowerBadgeFromCoordinates(textBoxes, imageWidth, imageHeight)
            val numeric = profileBadge?.let(::parseCompactNumeric)
            if (profileBadge != null && numeric != null) {
                power = PowerMetric(
                    puissanceTotaleTexte = profileBadge,
                    puissanceTotaleNumerique = numeric.toLong(),
                    niveauPrisonOuQG = wardenLevel,
                    incertain = false,
                    raisonIncertitude = null
                )
            }
        }

        // Profil joueur : la puissance est affichée avec une icône de poing,
        // juste avant la ligne « Eliminations », sans libellé « Puissance ».
        // La ligne numérique située avant « Eliminations » peut aussi être une
        // quantité de ressource (notamment Food). N'inférer la puissance depuis
        // cette position que si aucune ressource nommée ni rangée de ressources
        // supérieure n'a été détectée. La sécurité prime sur une valeur supposée.
        val hasPlayerProfileText = Regex("""\bID\s*[:#]?\s*[0-9]{5,}""", RegexOption.IGNORE_CASE).containsMatchIn(rawText) &&
            Regex("""\b(?:alliance|serveur|server|allianz|alleanza|alianza|ittifak|альянс|сервер)\b|联盟""", RegexOption.IGNORE_CASE).containsMatchIn(rawText)
        if (power == null && resources.isEmpty() && hasPlayerProfileText &&
            !hasPotentialTopResourceNumberRow(textBoxes, imageWidth, imageHeight)
        ) {
            val eliminationLabel = Regex("""(?:[ée]liminations?|eliminazion[ei]|eliminaciones|eliminierungen|eliminasyon(?:lar[ıi])?|убийств[а-яё]*|淘汰|击杀)""", RegexOption.IGNORE_CASE)
            val eliminationLineIndex = lines.indexOfFirst { eliminationLabel.containsMatchIn(it) }
            if (eliminationLineIndex >= 0) {
                val compactValueRegex = Regex("""\b\d+(?:[.,]\d+)?\s*[KMB]\b""", RegexOption.IGNORE_CASE)
                val candidate = (eliminationLineIndex downTo maxOf(0, eliminationLineIndex - 2))
                    .firstNotNullOfOrNull { lineIndex ->
                        val line = lines[lineIndex]
                        val beforeEliminations = if (lineIndex == eliminationLineIndex) {
                            (eliminationLabel.find(line)?.range?.first?.let { line.take(it) } ?: line)
                        } else {
                            line
                        }
                        compactValueRegex.findAll(beforeEliminations).lastOrNull()?.value?.trim()
                    }
                if (candidate != null) {
                    power = PowerMetric(
                        puissanceTotaleTexte = candidate,
                        puissanceTotaleNumerique = parseCompactNumeric(candidate)?.toLong(),
                        niveauPrisonOuQG = wardenLevel,
                        incertain = false,
                        raisonIncertitude = null
                    )
                }
            }
        }

        // Si aucune puissance explicite mais grand nombre de puissance top-bar (ex: "12.4M" ou "8,450,120")
        // Une grande quantité de ressource dans la barre supérieure ne doit jamais
        // être réinterprétée comme la puissance du joueur. Sans libellé explicite,
        // le fallback puissance n'est autorisé que si aucune ressource n'a été lue.
        // Dès que des boîtes OCR avec coordonnées existent, les nombres doivent
        // être interprétés à partir de leur position réelle (badge ou rangée HUD).
        // Le fallback textuel sans coordonnées pourrait prendre la nourriture
        // ou une autre ressource pour la puissance et empêcher le badge d'être lu.
        if (power == null && resources.isEmpty() && textBoxes.isEmpty() &&
            !powerRegex.containsMatchIn(rawText) &&
            !hasPotentialTopResourceNumberRow(textBoxes, imageWidth, imageHeight)
        ) {
            val topPowerLine = lines.take(6).firstOrNull { l ->
                Regex("""\b\d{1,3}(?:[.,\s]\d{3}){2,}\b|\b\d+(?:[.,]\d+)?\s*[MB]\b""").containsMatchIn(l)
            }
            if (topPowerLine != null) {
                val valueText = Regex("""\d{1,3}(?:[.,\s]\d{3}){2,}|\d+(?:[.,]\d+)?\s*[MB]""")
                    .find(topPowerLine)?.value?.trim() ?: topPowerLine
                power = PowerMetric(
                    puissanceTotaleTexte = valueText,
                    puissanceTotaleNumerique = parseCompactNumeric(valueText)?.toLong(),
                    niveauPrisonOuQG = wardenLevel,
                    incertain = true,
                    raisonIncertitude = "Nombre détecté en haut d'écran (probablement Puissance)"
                )
            }
        }

        // Secours ciblé pour le titre français sur deux lignes. Cette passe
        // indépendante évite qu'une autre branche de lecture OCR empêche
        // l'association du niveau explicitement affiché au Bureau du directeur.
        if (wardenLevel == null) {
            val frenchWardenLine = lines.indexOfFirst {
                it.contains("bureau du directeur", ignoreCase = true)
            }
            if (frenchWardenLine >= 0) {
                val frenchLevelRegex = Regex(
                    """(?:niveau|niv\.?)\s*[:：#-]?\s*([0-9]{1,2})""",
                    RegexOption.IGNORE_CASE
                )
                val sameLineLevel = frenchLevelRegex.find(lines[frenchWardenLine])?.groupValues?.get(1)
                val nextLineLevel = lines.getOrNull(frenchWardenLine + 1)
                    ?.let(frenchLevelRegex::find)?.groupValues?.get(1)
                (sameLineLevel ?: nextLineLevel)?.let { level ->
                    wardenLevel = "Niv. $level"
                }
            }
        }

        if (power != null && (power?.niveauPrisonOuQG == null || power?.niveauLaboratoireForticlad == null) &&
            (wardenLevel != null || forticladLabLevel != null)
        ) {
            power = power?.copy(
                niveauPrisonOuQG = power?.niveauPrisonOuQG ?: wardenLevel,
                niveauLaboratoireForticlad = power?.niveauLaboratoireForticlad ?: forticladLabLevel
            )
        } else if (power == null && (wardenLevel != null || forticladLabLevel != null)) {
            // Les niveaux explicitement libellés restent utiles même sans puissance.
            // Le laboratoire Forticlad et le QG sont conservés dans des champs distincts.
            power = PowerMetric(
                puissanceTotaleTexte = "Non mesurée",
                niveauPrisonOuQG = wardenLevel,
                niveauLaboratoireForticlad = forticladLabLevel,
                incertain = false,
                raisonIncertitude = null
            )
        }

        // Ne jamais mélanger des valeurs nommées avec une supposition par position.
        // Le mode positionnel n'est utilisé que si aucune ressource n'a été lue par son nom.
        val topNumbers = topResourceNumberBoxes(textBoxes, imageWidth, imageHeight)
        // Les compteurs HUD ne portent pas leur libellé OCR. Leur attribuer un type
        // par simple ordre horizontal est trop fragile : la barre varie selon l'écran.
        // On conserve les valeurs pour revue, mais elles ne deviennent jamais un stock.
        if (resources.isEmpty() && topNumbers.isNotEmpty()) {
            topNumbers.forEachIndexed { index, box ->
                uncertain.add(
                    UncertainItem(
                        champ = "Compteur HUD non identifié " + (index + 1),
                        valeurObservee = box.text.trim(),
                        raison = "Icône/libellé de ressource non reconnu ; attribution automatique interdite."
                    )
                )
            }
        }

        val screenRecognition = ScreenRecognitionEngine.analyze(rawText)
        // Conserver une trace exploitable même si l'OCR lit l'écran d'amélioration
        // mais ne parvient pas à distinguer la pièce. Aucun niveau n'est déduit.
        if (screenRecognition.category == "equipements" && equipment.isEmpty()) {
            val observedMaterials = lines.filter { line ->
                listOf(
                    "magnet", "aimant", "potential coil", "precision gear", "mıknatıs",
                    "магнит", "магнитная катушка", "磁铁", "精密齿轮",
                    "magnete", "ingranaggio di precisione", "bobina potenziale"
                ).any { line.contains(it, ignoreCase = true) }
            }.take(4).joinToString(" | ")
            val isExclusive = rawText.contains("exclusive", true) ||
                rawText.contains("exclusif", true) ||
                rawText.contains("exklusiv", true) ||
                rawText.contains("özel ekipman", true) ||
                rawText.contains("эксклюзив", true) ||
                rawText.contains("专属装备", true) ||
                rawText.contains("esclusivo", true)
            equipment.add(
                EquipmentRecord(
                    id = if (isExclusive) "exclusive_equipment_screen" else "hero_equipment_screen",
                    piece = if (isExclusive) "Équipement exclusif" else "Équipement de héros",
                    materiaux = observedMaterials,
                    texteObserve = lines.take(10).joinToString(" · ").take(220),
                    incertain = true,
                    raisonIncertitude = "Écran d'amélioration reconnu, mais pièce ou niveau non identifiés avec certitude"
                )
            )
        }

        val detectedCategory = when {
            screenRecognition.category != "ocr_local" -> screenRecognition.category
            equipment.isNotEmpty() -> "equipements"
            heroes.isNotEmpty() -> "heros"
            robots.isNotEmpty() -> "robots"
            resources.isNotEmpty() -> "ressources"
            power != null -> "profil"
            else -> "ocr_local"
        }
        if (screenRecognition.needsVisualConfirmation && screenRecognition.category != "ocr_local") {
            uncertain.add(
                UncertainItem(
                    champ = "Type de capture",
                    valeurObservee = detectedCategory,
                    raison = "Classification OCR de confiance ${screenRecognition.confidence}; vérification visuelle recommandée."
                )
            )
        }

        if (screenRecognition.category == "equipements" && equipment.isEmpty()) {
            uncertain.add(UncertainItem(
                champ = "Équipement",
                valeurObservee = "Écran d'amélioration d'équipement détecté",
                raison = "Les pièces, niveaux et matériaux ne sont pas encore lisibles avec certitude dans ce texte OCR."
            ))
        }

        if (screenRecognition.category == "robots" && robots.isEmpty()) {
            uncertain.add(UncertainItem(
                champ = "Robot",
                valeurObservee = "Écran de robot détecté",
                raison = "L'écran est identifié, mais aucun modèle et niveau exacts n'ont été lus. Vérification visuelle nécessaire."
            ))
        }
        if (screenRecognition.category == "ressources" && resources.isEmpty()) {
            uncertain.add(UncertainItem(
                champ = "Ressources",
                valeurObservee = "Écran de ressources détecté",
                raison = "Les icônes et quantités ne sont pas encore associées avec certitude par l'OCR textuel."
            ))
        }

        if (lines.isEmpty()) {
            uncertain.add(
                UncertainItem(
                    champ = "Texte OCR",
                    valeurObservee = "Aucun texte reconnu",
                    raison = "Capture sombre, sans texte lisible ou en chargement"
                )
            )
        }

        val ocrSnippet = if (lines.isNotEmpty()) {
            lines.take(6).joinToString(" · ").take(240)
        } else {
            "Image capturée (aucun texte OCR lisible)"
        }

        // Les lignes de niveau peuvent être reconnues après la ligne de puissance
        // dans l'ordre OCR. Réconcilier les métadonnées une fois toute la capture lue.
        power = power?.copy(
            niveauPrisonOuQG = wardenLevel,
            niveauLaboratoireForticlad = forticladLabLevel
        )

        return LocalOcrExtraction(
            rawText = rawText,
            detectedCategory = detectedCategory,
            ocrSnippet = ocrSnippet,
            power = power,
            resources = resources,
            heroes = heroes,
            robots = robots,
            uncertainItems = uncertain,
            equipment = equipment,
            resourceStatsRows = resourceStatsRows,
            buildingLevels = buildingLevels
        )
    }

    /**
     * Conserves les deux quantités d'une ligne uniquement si les deux en-têtes
     * sont présents et si exactement deux valeurs sont lisibles sur la même ligne.
     * Une cellule manquante ne décale jamais les valeurs des lignes suivantes.
     */
    private fun parseResourceStatsRows(rawText: String, textBoxes: List<OcrTextBox>): List<ResourceStatsRow> {
        // Alias des libellés de lignes du tableau : toutes les langues du jeu
        // aboutissent au même nom canonique sans changer l'ordre des colonnes.
        val labels = listOf(
            "Argent liquide" to "Argent liquide (Cash)", "Cash" to "Argent liquide (Cash)",
            "Liquid Cash" to "Argent liquide (Cash)", "Bargeld" to "Argent liquide (Cash)",
            "Nakit" to "Argent liquide (Cash)", "Наличные" to "Argent liquide (Cash)",
            "现金" to "Argent liquide (Cash)", "Contanti" to "Argent liquide (Cash)",
            "Nourriture" to "Nourriture (Food)", "Food" to "Nourriture (Food)",
            "Nahrung" to "Nourriture (Food)", "Yiyecek" to "Nourriture (Food)",
            "Еда" to "Nourriture (Food)", "食物" to "Nourriture (Food)", "Cibo" to "Nourriture (Food)",
            "Bois" to "Bois (Wood)", "Wood" to "Bois (Wood)", "Holz" to "Bois (Wood)",
            "Odun" to "Bois (Wood)", "Дерево" to "Bois (Wood)", "木材" to "Bois (Wood)", "Legno" to "Bois (Wood)",
            "Acier" to "Acier (Steel)", "Steel" to "Acier (Steel)", "Stahl" to "Acier (Steel)",
            "Çelik" to "Acier (Steel)", "Сталь" to "Acier (Steel)", "钢材" to "Acier (Steel)", "Acciaio" to "Acier (Steel)",
            "Essence" to "Essence (Gasoline)", "Gasoline" to "Essence (Gasoline)",
            "Benzin" to "Essence (Gasoline)", "Бензин" to "Essence (Gasoline)",
            "汽油" to "Essence (Gasoline)", "Benzina" to "Essence (Gasoline)",
            "Carte en or" to "Carte en or (Gold Card)", "Carta d’oro" to "Carte en or (Gold Card)", "Carta d'oro" to "Carte en or (Gold Card)", "Gold Card" to "Carte en or (Gold Card)",
            "Endurance" to "Endurance (Stamina)", "Resistenza" to "Endurance (Stamina)", "Stamina" to "Endurance (Stamina)",
            "Ausdauer" to "Endurance (Stamina)", "体力" to "Endurance (Stamina)",
            "EXP d'équipement" to "EXP d'équipement (Equipment EXP)",
            "Equipment EXP" to "EXP d'équipement (Equipment EXP)", "EXP equipaggiamento" to "EXP d'équipement (Equipment EXP)", "Ausrüstungs-EP" to "EXP d'équipement (Equipment EXP)",
            "XP de héros" to "XP de héros (Hero XP)", "Hero XP" to "XP de héros (Hero XP)", "XP eroe" to "XP de héros (Hero XP)", "EXP eroe" to "XP de héros (Hero XP)",
            "Helden-EP" to "XP de héros (Hero XP)"
        )
        val numberRegex = Regex("(?:[0-9]{1,3}(?:[ ,][0-9]{3})+|[0-9]+(?:[.,][0-9]+)?)(?:mio|mrd|тыс\\.?|млн\\.?|млрд\\.?|万|亿|만|억|[kmbKMB])?")
        val normalizedBoxes = textBoxes.filter { it.text.isNotBlank() && it.right > it.left && it.bottom > it.top }
        val objectsHeader = normalizedBoxes.firstOrNull {
            Regex("total\\s+des\\s+objets|total\\s+items|totale\\s+oggetti|gesamt\\s+gegenstände|toplam\\s+öğe|всего\\s+предметов|物品总数", RegexOption.IGNORE_CASE).containsMatchIn(it.text)
        }
        val totalsHeader = normalizedBoxes.firstOrNull {
            Regex("ressources\\s+totales|total\\s+resources|risorse\\s+totali|gesamte\\s+ressourcen|toplam\\s+kaynak|всего\\s+ресурсов|资源总量", RegexOption.IGNORE_CASE).containsMatchIn(it.text)
        }

        // La géométrie des boîtes est prioritaire : chaque quantité est affectée
        // à la colonne dont l'en-tête est au-dessus, jamais selon son seul ordre OCR.
        if (objectsHeader != null && totalsHeader != null) {
            val objectCenterX = (objectsHeader.left + objectsHeader.right) / 2
            val totalsCenterX = (totalsHeader.left + totalsHeader.right) / 2
            // Les deux colonnes doivent être géométriquement ordonnées. Si les
            // en-têtes sont inversés ou superposés, ne jamais retomber sur l'ordre
            // textuel OCR : il pourrait attribuer une valeur à la mauvaise colonne.
            if (objectCenterX >= totalsCenterX || objectsHeader.right >= totalsHeader.left) {
                return emptyList()
            }
            val result = mutableListOf<ResourceStatsRow>()
                val labelBoxes = normalizedBoxes.mapNotNull { box ->
                    val entry = labels.firstOrNull { (label, _) ->
                        Regex("^" + Regex.escape(label) + "(?:\\s|$)", RegexOption.IGNORE_CASE).containsMatchIn(box.text.trim())
                    } ?: return@mapNotNull null
                    box to entry
                }
                labelBoxes.forEach { (labelBox, entry) ->
                    val rowCenterY = (labelBox.top + labelBox.bottom) / 2
                    val rowTolerance = maxOf(24, (labelBox.bottom - labelBox.top) * 2)
                    val rowBoxes = normalizedBoxes.filter { box ->
                        val centerY = (box.top + box.bottom) / 2
                        kotlin.math.abs(centerY - rowCenterY) <= rowTolerance &&
                            box.left >= labelBox.right - 4 &&
                            box.text.trim() != labelBox.text.trim()
                    }
                    val objectValues = rowBoxes.filter { (it.left + it.right) / 2 < (objectCenterX + totalsCenterX) / 2 }
                        .flatMap { numberRegex.findAll(it.text).map { match -> match.value }.toList() }
                    val totalValues = rowBoxes.filter { (it.left + it.right) / 2 >= (objectCenterX + totalsCenterX) / 2 }
                        .flatMap { numberRegex.findAll(it.text).map { match -> match.value }.toList() }
                    if (objectValues.size != 1 || totalValues.size != 1) return@forEach
                    val first = parseCompactNumeric(objectValues.single())
                    val second = parseCompactNumeric(totalValues.single())
                    result.add(ResourceStatsRow(
                        entry.second, objectValues.single(), totalValues.single(), first, second,
                        first == null || second == null,
                        if (first == null || second == null) "Une quantité du tableau n'a pas pu être convertie" else null
                    ))
                }
            return result.distinctBy { it.nom }
        }

        // Si des boîtes OCR existent, mais que les deux en-têtes n'ont pas pu
        // être localisés, l'ordre du texte brut n'est pas une preuve de colonne.
        // Le fallback textuel reste réservé aux appels sans aucune coordonnée.
        if (textBoxes.isNotEmpty()) return emptyList()

        val hasObjectsHeader = Regex("total\\s+des\\s+objets|total\\s+items|totale\\s+oggetti|gesamt\\s+gegenstände|toplam\\s+öğe|всего\\s+предметов|物品总数", RegexOption.IGNORE_CASE).containsMatchIn(rawText)
        val hasResourcesHeader = Regex("ressources\\s+totales|total\\s+resources|risorse\\s+totali|gesamte\\s+ressourcen|toplam\\s+kaynak|всего\\s+ресурсов|资源总量", RegexOption.IGNORE_CASE).containsMatchIn(rawText)
        if (!hasObjectsHeader || !hasResourcesHeader) return emptyList()
        val result = mutableListOf<ResourceStatsRow>()
        rawText.lines().forEach { rawLine ->
            val line = rawLine.trim()
            val entry = labels.firstOrNull { (label, _) ->
                line.startsWith(label, ignoreCase = true) && line.length > label.length &&
                    (line[label.length].isWhitespace() || line[label.length] == ':' || line[label.length] == '：')
            } ?: return@forEach
            val remainder = line.drop(entry.first.length).trim().trimStart(':', '：').trim()
            val values = numberRegex.findAll(remainder).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
            if (values.size != 2) return@forEach
            val first = parseCompactNumeric(values[0])
            val second = parseCompactNumeric(values[1])
            result.add(ResourceStatsRow(entry.second, values[0], values[1], first, second,
                first == null || second == null,
                if (first == null || second == null) "Une quantité du tableau n'a pas pu être convertie" else null))
        }
        return result
    }

    private fun normalizeEquipmentText(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun normalizeHeroText(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    private fun matchesHeroName(canonicalName: String, line: String): Boolean {
        val normalizedLine = " ${normalizeHeroText(line)} "
        val words = normalizedLine.trim().split(Regex("\\s+")).filter { it.isNotBlank() }

        // Les alias/traductions doivent correspondre exactement : les comparer
        // de façon approximative crée des collisions (ex. « Berry » / « Terry »).
        val exactNames = listOf(canonicalName) + HERO_ALIASES[canonicalName].orEmpty()
        if (exactNames.any { candidate ->
                val normalized = normalizeHeroText(candidate)
                normalized.isNotBlank() && normalizedLine.contains(" $normalized ")
            }) return true

        // La tolérance OCR ne s'applique qu'au nom canonique, jamais aux alias.
        val target = normalizeHeroText(canonicalName)
        val targetWords = target.split(Regex("\\s+")).filter { it.isNotBlank() }
        return if (targetWords.size > 1) {
            targetWords.all { expected ->
                words.any { actual ->
                    expected.length >= 6 &&
                        kotlin.math.abs(actual.length - expected.length) <= 1 &&
                        editDistance(actual, expected) <= 1
                }
            }
        } else {
            val expected = targetWords.firstOrNull() ?: return false
            if (expected.length < 5) false
            else words.any { actual ->
                val maxDistance = if (expected.length >= 9) 2 else 1
                kotlin.math.abs(actual.length - expected.length) <= maxDistance &&
                    editDistance(actual, expected) <= maxDistance
            }
        }
    }

    private fun editDistance(left: String, right: String): Int {
        if (left == right) return 0
        if (left.isEmpty()) return right.length
        if (right.isEmpty()) return left.length
        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = i + 1
            for (j in right.indices) {
                val cost = if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }
            previous = current
        }
        return previous[right.length]
    }

    private fun parseCompactNumeric(text: String): Double? {
        val original = text.trim().lowercase()
        if (original.isEmpty()) return null
        val suffix = Regex("""(тыс\.?|млн\.?|млрд\.?|mio|mrd|[kmb]|万|亿|만|억)$""", RegexOption.IGNORE_CASE)
            .find(original)?.value
        val multiplier = when (suffix?.trimEnd('.')) {
            "k", "тыс" -> 1_000.0
            "m", "mio", "млн" -> 1_000_000.0
            "b", "mrd", "млрд" -> 1_000_000_000.0
            "万", "만" -> 10_000.0
            "亿", "억" -> 100_000_000.0
            else -> 1.0
        }
        val spacedNumber = (if (suffix != null) original.dropLast(suffix.length) else original).trimEnd()
        if (spacedNumber.any(Char::isWhitespace)) {
            val groups = spacedNumber.trim().split(Regex("\\s+"))
            val validFirstGroup = groups.firstOrNull()?.matches(Regex("[0-9]{1,3}")) == true
            val followingGroups = groups.drop(1)
            val validFollowingGroups = followingGroups.isNotEmpty() &&
                followingGroups.dropLast(1).all { group -> Regex("[0-9]{3}").matches(group) } &&
                followingGroups.last().let { group ->
                    Regex("[0-9]{3}(?:[.,][0-9]+)?").matches(group)
                }
            if (!validFirstGroup || !validFollowingGroups) return null
        }
        val cleaned = original.replace(Regex("\\s+"), "")
        val rawNumber = if (suffix != null) cleaned.dropLast(suffix.length) else cleaned
        if (rawNumber.isEmpty() || !Regex("[0-9.,]+").matches(rawNumber)) return null

        val hasComma = rawNumber.contains(',')
        val hasDot = rawNumber.contains('.')
        val normalized = when {
            // En format mixte, le dernier séparateur est décimal ; les groupes
            // précédents doivent être des milliers de trois chiffres.
            hasComma && hasDot -> {
                val decimalIndex = rawNumber.lastIndexOfAny(charArrayOf(',', '.'))
                val integerPart = rawNumber.substring(0, decimalIndex)
                val decimalPart = rawNumber.substring(decimalIndex + 1)
                val groups = integerPart.split(',', '.')
                if (groups.isEmpty() || groups.first().length !in 1..3 ||
                    groups.drop(1).any { it.length != 3 } ||
                    decimalPart.isEmpty() || !decimalPart.all(Char::isDigit)
                ) return null
                groups.joinToString("") + "." + decimalPart
            }
            hasComma || hasDot -> {
                val separator = if (hasComma) ',' else '.'
                val groups = rawNumber.split(separator)
                if (groups.any { it.isEmpty() }) return null
                when {
                    groups.size == 1 -> groups[0]
                    groups.size == 2 && groups[1].length == 3 -> groups.joinToString("")
                    groups.size == 2 && groups[1].all(Char::isDigit) -> groups.joinToString(".")
                    groups.size > 2 && groups.first().length in 1..3 &&
                        groups.drop(1).all { it.length == 3 } -> groups.joinToString("")
                    else -> return null
                }
            }
            else -> rawNumber
        }
        val value = normalized.toDoubleOrNull()?.times(multiplier) ?: return null
        // Une valeur hors plage ne doit jamais devenir Long.MAX_VALUE lors de
        // la conversion de puissance, ni Infinity dans les stocks de ressources.
        return value.takeIf { it.isFinite() && it < Long.MAX_VALUE.toDouble() }
    }
}

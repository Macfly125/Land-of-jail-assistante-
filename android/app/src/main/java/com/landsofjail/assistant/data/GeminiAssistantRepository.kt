package com.landsofjail.assistant.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import com.landsofjail.assistant.model.AdviceMode
import com.landsofjail.assistant.model.AdviceRecommendation
import com.landsofjail.assistant.model.AppLanguage
import com.landsofjail.assistant.model.GroundedWebSource
import com.landsofjail.assistant.model.HeroRecord
import com.landsofjail.assistant.model.PlayerRole
import com.landsofjail.assistant.model.RobotRecord
import com.landsofjail.assistant.model.ScreenshotAnalysis
import com.landsofjail.assistant.model.TacticalAdviceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class GameIntelItem(
    val id: String = "",
    val title: String = "",
    val category: String = "other",
    val summary: String = "",
    val details: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val sourceAuthority: String = "community",
    val confidence: Double = 0.0,
    val status: String = "to_verify",
    val detectedAt: String = "",
    val requiresReview: Boolean = true
)

@Serializable
data class GameIntelSource(
    val name: String = "",
    val url: String = "",
    val authority: String = "",
    val checkedAt: String = "",
    val available: Boolean = false
)

@Serializable
data class GameIntelSnapshot(
    val status: String = "sources_unavailable",
    val checkedAt: String = "",
    val gameVersion: String? = null,
    val items: List<GameIntelItem> = emptyList(),
    val sources: List<GameIntelSource> = emptyList(),
    val message: String = "",
    val cached: Boolean = false,
    val refreshLimited: Boolean = false,
    val warning: String? = null
)

class GeminiAssistantRepository(
    private val backendBaseUrl: String = ""
) {
    // Exposé à l'interface pour éviter toute requête réseau quand le mode local-first est actif.
    val isRemoteBackendEnabled: Boolean
        get() = backendBaseUrl.isNotBlank()
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun analyzeSharedScreenshot(
        context: Context,
        imageUri: Uri,
        playerRole: PlayerRole,
        note: String?
    ): Result<ScreenshotAnalysis> = withContext(Dispatchers.IO) {
        runCatching {
            val mimeType = context.contentResolver.getType(imageUri) ?: "image/png"
            val bytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
                ?: error("Impossible de lire la capture partagée.")
            val (optimizedMimeType, optimizedBytes) = prepareImageForAi(bytes, mimeType)
            val base64 = Base64.encodeToString(optimizedBytes, Base64.NO_WRAP)
            analyzeBase64Screenshot(base64, optimizedMimeType, imageUri.toString(), playerRole, note)
        }
    }

    private fun prepareImageForAi(bytes: ByteArray, mimeType: String): Pair<String, ByteArray> {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return@runCatching mimeType to bytes

            val maxDimension = maxOf(width, height)
            if (maxDimension <= 2560 && bytes.size <= 1_500_000) {
                return@runCatching mimeType to bytes
            }

            var sampleSize = 1
            while (maxOf(width / sampleSize, height / sampleSize) > 2560) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return@runCatching mimeType to bytes

            val decodedMax = maxOf(decoded.width, decoded.height)
            val scale = minOf(1f, 2560f / decodedMax.toFloat())
            val outputBitmap = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).roundToInt().coerceAtLeast(1),
                    (decoded.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
            } else decoded

            val output = ByteArrayOutputStream()
            val compressed = outputBitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            if (outputBitmap !== decoded) decoded.recycle()
            outputBitmap.recycle()
            if (!compressed || output.size() == 0) mimeType to bytes else "image/jpeg" to output.toByteArray()
        }.getOrDefault(mimeType to bytes)
    }

    suspend fun analyzeBase64Screenshot(
        imageBase64: String,
        mimeType: String,
        imageLabel: String,
        playerRole: PlayerRole,
        note: String?,
        language: AppLanguage = AppLanguage.FR
    ): ScreenshotAnalysis = withContext(Dispatchers.IO) {
        check(isRemoteBackendEnabled) {
            "Analyse visuelle distante désactivée : la capture sera traitée par le moteur OCR local."
        }
        val payload = buildJsonObject {
            put("imageBase64", imageBase64)
            put("mimeType", mimeType)
            put("playerRole", playerRole.labelFr)
            put("language", language.code)
            if (!note.isNullOrBlank()) put("note", note)
        }

        val request = Request.Builder()
            .url("$backendBaseUrl/api/analyze-screenshot")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: error("Réponse vide du serveur.")
            if (!response.isSuccessful || !body.trimStart().startsWith("{")) {
                error("Analyse OCR locale utilisée.")
            }

            val wrapper = json.decodeFromString<AnalyzeWrapper>(body)
            wrapper.analysis.copy(
                id = UUID.randomUUID().toString(),
                analyzedAtIso = wrapper.analyzedAt,
                imageUriString = imageLabel
            )
        }
    }

    suspend fun fetchGameIntel(forceRefresh: Boolean = false): Result<GameIntelSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            check(isRemoteBackendEnabled) {
                "Veille distante désactivée. Les dernières données enregistrées restent disponibles hors ligne."
            }
            val suffix = if (forceRefresh) "?refresh=1" else ""
            val request = Request.Builder()
                .url("${backendBaseUrl.trimEnd('/')}/api/game-intel$suffix")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful || !body.trimStart().startsWith("{")) {
                    if (response.code == 404) {
                        return@use GameIntelSnapshot(
                            status = "sources_unavailable",
                            checkedAt = Instant.now().toString(),
                            message = "La veille attend le déploiement de la nouvelle version du serveur. Les autres fonctions de l'application restent disponibles. Appuyez sur « Actualiser » après la mise à jour du serveur."
                        )
                    }
                    error("Veille du jeu indisponible (HTTP ${response.code}).")
                }
                json.decodeFromString<GameIntelSnapshot>(body)
            }
        }
    }

    suspend fun fetchTacticalAdvice(
        mode: AdviceMode,
        language: AppLanguage,
        playerRole: PlayerRole,
        heroes: List<HeroRecord>,
        powerText: String?,
        robots: List<RobotRecord> = emptyList()
    ): Result<TacticalAdviceResult> = withContext(Dispatchers.IO) {
        runCatching {
            val apiLang = when (language) {
                AppLanguage.ZH -> "zh"
                else -> language.code
            }
            val backendAttempt = runCatching {
                val payload = AdviceRequestPayload(
                    mode = mode.apiId,
                    language = apiLang,
                    playerRole = playerRole.name.lowercase(),
                    playerRoleLabel = playerRole.labelFr,
                    heroes = heroes,
                    powerText = powerText,
                    robots = robots
                )
                val request = Request.Builder()
                    .url("$backendBaseUrl/api/advice")
                    .post(json.encodeToString(payload).toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    val body = response.body?.string() ?: ""
                    if (response.isSuccessful && body.trimStart().startsWith("{")) {
                        json.decodeFromString<AdviceWrapper>(body).advice
                    } else {
                        error("Le service de conseils est indisponible (HTTP ${response.code}).")
                    }
                }
            }

            backendAttempt.getOrElse {
                fetchDirectInternetGuides(
                    mode = mode,
                    language = language,
                    playerRole = playerRole,
                    heroes = heroes,
                    robots = robots
                )
            }
        }
    }

    private data class DirectPost(
        val title: String,
        val excerpt: String,
        val url: String,
        val dateStr: String?,
        val imageUrl: String?
    )

    private fun fetchDirectInternetGuides(
        mode: AdviceMode,
        language: AppLanguage,
        playerRole: PlayerRole,
        heroes: List<HeroRecord>,
        robots: List<RobotRecord>
    ): TacticalAdviceResult {
        val collected = mutableListOf<DirectPost>()
        val seenLinks = mutableSetOf<String>()

        // 1. Sites natifs dans la langue choisie sur lojwiki.com (FR, TR, RU, ZH, DE, EN)
        for (slug in mode.wikiSlugs) {
            val wikiUrl = "https://lojwiki.com${language.wikiPrefix}$slug"
            runCatching {
                val req = Request.Builder()
                    .url(wikiUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val html = resp.body?.string().orEmpty()
                    if (resp.isSuccessful && html.isNotBlank()) {
                        val title = Regex("<title>([^<]+)</title>", RegexOption.IGNORE_CASE)
                            .find(html)?.groupValues?.get(1)
                            ?.replace(Regex("\\s*\\|\\s*Lands of Jail.*$", RegexOption.IGNORE_CASE), "")
                            ?.trim()
                            .orEmpty()
                        val desc = Regex(
                            """<meta\s+name=["']description["']\s+content=["']([^"']+)["']""",
                            RegexOption.IGNORE_CASE
                        ).find(html)?.groupValues?.get(1).orEmpty()
                        val imgs = Regex("""https://img\.lojwiki\.com/[^\s"'<>]+\.(?:webp|png|jpg|jpeg)""", RegexOption.IGNORE_CASE)
                            .findAll(html).map { it.value }.toList()
                        val photo = imgs.firstOrNull { it.contains("/banners/") } ?: imgs.firstOrNull()

                        if (title.isNotBlank() && seenLinks.add(wikiUrl)) {
                            collected.add(
                                DirectPost(
                                    title = cleanHtml(title),
                                    excerpt = cleanHtml(desc),
                                    url = wikiUrl,
                                    dateStr = null,
                                    imageUrl = photo
                                )
                            )
                        }
                    }
                }
            }
        }

        // 2. Guides détaillés + photos depuis lojxlab.com
        val encoded = URLEncoder.encode(mode.searchKeyword, "UTF-8")
        val lojxlabUrls = buildList {
            add("https://lojxlab.com/wp-json/wp/v2/posts?per_page=8&_embed=wp:featuredmedia&search=$encoded&_fields=date,modified,link,title,excerpt,content,_links,_embedded")
            if (heroes.isNotEmpty()) {
                val heroEnc = URLEncoder.encode(heroes.first().nom, "UTF-8")
                add("https://lojxlab.com/wp-json/wp/v2/posts?per_page=4&_embed=wp:featuredmedia&search=$heroEnc&_fields=date,modified,link,title,excerpt,content,_links,_embedded")
            }
        }

        for (u in lojxlabUrls) {
            runCatching {
                val req = Request.Builder()
                    .url(u)
                    .header("Accept", "application/json")
                    .header("User-Agent", "LandsOfJailAssistantAndroid/1.5")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string() ?: ""
                    if (resp.isSuccessful && raw.trimStart().startsWith("[")) {
                        val arr = json.parseToJsonElement(raw).jsonArray
                        val parsed = arr.mapNotNull { el ->
                            val obj = el as? JsonObject ?: return@mapNotNull null
                            val link = obj["link"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (link.isBlank()) return@mapNotNull null
                            val rawDate = (obj["modified"]?.jsonPrimitive?.contentOrNull
                                ?: obj["date"]?.jsonPrimitive?.contentOrNull.orEmpty())
                                .take(10)
                                .ifBlank { null }
                            val rawTitle = cleanHtml(
                                obj["title"]?.jsonObject?.get("rendered")?.jsonPrimitive?.contentOrNull.orEmpty()
                            )
                            val rawExcerpt = cleanHtml(
                                obj["excerpt"]?.jsonObject?.get("rendered")?.jsonPrimitive?.contentOrNull.orEmpty()
                            )
                            val contentHtml =
                                obj["content"]?.jsonObject?.get("rendered")?.jsonPrimitive?.contentOrNull.orEmpty()
                            val photo = extractPostImageUrl(obj, contentHtml)

                            DirectPost(
                                title = translateSafely(rawTitle, language),
                                excerpt = translateSafely(rawExcerpt, language),
                                url = link,
                                dateStr = rawDate,
                                imageUrl = photo
                            )
                        }.sortedByDescending { p ->
                            when {
                                language == AppLanguage.DE && p.url.contains("/de/") -> 4
                                p.url.contains("/blog/") -> 2
                                else -> 1
                            }
                        }

                        for (p in parsed) {
                            if (seenLinks.add(p.url)) {
                                collected.add(p)
                            }
                        }
                    }
                }
            }
        }

        // 3. Sources communautaires ciblées par événement (guides, vidéos référencées, héros et robots).
        // Les pages sont relues en direct : aucune date ou compétence n'est inventée hors du contenu source.
        val curatedUrls = buildList {
            add("https://lojxlab.com/heropedia/")
            add("https://lojxlab.com/guides/blog/")
            when (mode) {
                AdviceMode.TRIAL_CAGE -> {
                    add("https://guideloj.com/fr/events/alliance/trial-cage-rally")
                    add("https://lojxlab.com/topic/cage/")
                    add("https://lojxlab.com/library/lands-of-jail-robot-upgrade-cost/")
                    add("https://loj.dookee.ru/en/knowledge/cage/")
                    add("https://lojstrats.com/")
                }
                AdviceMode.CRYSTAL_CLASH -> {
                    add("https://guideloj.com/fr/events/alliance/crystal-clash")
                    add("https://lojxlab.com/guides/blog/")
                }
                AdviceMode.SANDSEA_CONQUEST ->
                    add("https://guideloj.com/fr/events/alliance/sandsea-conquest")
                AdviceMode.SVS ->
                    add("https://lojxlab.com/topic/svs/")
                AdviceMode.TURMOIL_SURGE ->
                    add("https://guideloj.com/fr/events/alliance/turmoil-surge")
                AdviceMode.GOLD_HUNTER ->
                    add("https://lojxlab.com/topic/gold-hunter/")
                AdviceMode.GORILLA_LEGION ->
                    add("https://lojstrats.com/")
            }
        }.distinct()

        for (sourceUrl in curatedUrls) {
            if (sourceUrl in seenLinks) continue
            runCatching {
                val request = Request.Builder()
                    .url(sourceUrl)
                    .header("User-Agent", "LandsOfJailAssistantAndroid/1.6")
                    .build()
                client.newCall(request).execute().use { response ->
                    val html = response.body?.string().orEmpty()
                    if (response.isSuccessful && html.isNotBlank()) {
                        val title = (
                            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                                .find(html)?.groupValues?.get(1)
                                ?: Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                                    .find(html)?.groupValues?.get(1)
                            ).orEmpty().let(::cleanHtml)
                        val metaDescription = Regex(
                            """<meta[^>]+name=["']description["'][^>]+content=["']([^"']+)["']""",
                            RegexOption.IGNORE_CASE
                        ).find(html)?.groupValues?.get(1).orEmpty()
                        val firstParagraph = Regex(
                            "<p[^>]*>(.*?)</p>",
                            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                        ).find(html)?.groupValues?.get(1).orEmpty()
                        val excerpt = cleanHtml(metaDescription).ifBlank {
                            cleanHtml(firstParagraph).take(650)
                        }
                        if (title.isNotBlank() && seenLinks.add(sourceUrl)) {
                            collected.add(
                                DirectPost(
                                    title = translateSafely(title, language),
                                    excerpt = translateSafely(excerpt, language),
                                    url = sourceUrl,
                                    dateStr = null,
                                    imageUrl = null
                                )
                            )
                        }
                    }
                }
            }
        }

        if (collected.isEmpty()) {
            error("Aucun guide Internet accessible. Vérifiez votre connexion.")
        }

        val modeLabel = mode.titleFor(language)
        val nowIso = Instant.now().toString()

        val recommendations = collected.take(4).map { post ->
            AdviceRecommendation(
                titre = post.title.ifBlank { modeLabel },
                detail = post.excerpt.ifBlank { mode.briefFor(language) },
                // Aucune association héros-guide n'est prouvée par le simple titre/extrait d'une page.
                herosCibles = emptyList(),
                incertain = true,
                raisonIncertitude = when (language) {
                    AppLanguage.FR -> "Guide externe trouvé, mais compatibilité avec vos héros non vérifiée."
                    AppLanguage.EN -> "External guide found, but compatibility with your heroes has not been verified."
                    AppLanguage.DE -> "Externer Guide gefunden, aber die Kompatibilität mit deinen Helden wurde nicht geprüft."
                    AppLanguage.TR -> "Harici rehber bulundu, ancak kahramanlarınla uyumluluğu doğrulanmadı."
                    AppLanguage.RU -> "Найдено внешнее руководство, но его совместимость с вашими героями не проверена."
                    AppLanguage.ZH -> "已找到外部攻略，但尚未验证其是否适用于你的英雄。"
                    AppLanguage.IT -> "Guida esterna trovata, ma la compatibilità con i tuoi eroi non è stata verificata."
                    AppLanguage.JA -> "外部ガイドが見つかりましたが、あなたの英雄との適合性は確認されていません。"
                    AppLanguage.KO -> "외부 가이드를 찾았지만 보유 영웅과의 적합성은 확인되지 않았습니다."
                },
                imageUrl = post.imageUrl
            )
        }

        val sources = collected.take(8).map { post ->
            GroundedWebSource(
                title = post.title.ifBlank { post.url },
                url = post.url,
                detectedDate = post.dateStr,
                imageUrl = post.imageUrl
            )
        }

        val heroNames = heroes.map { it.nom.trim() }.filter { it.isNotBlank() }.distinct()
        val tacticalBase = mode.briefFor(language)
        val synthText = when (language) {
            AppLanguage.FR -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.TR -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.RU -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.ZH -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.DE -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.EN -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.IT -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
            AppLanguage.JA, AppLanguage.KO -> "$modeLabel (${playerRole.labelFor(language)}) — $tacticalBase"
        }

        val compText = if (heroNames.isNotEmpty()) {
            when (language) {
                AppLanguage.FR -> "Héros détectés : ${heroNames.joinToString(", ")}."
                AppLanguage.TR -> "Tespit edilen kahramanlar: ${heroNames.joinToString(", ")}."
                AppLanguage.RU -> "Обнаруженные герои: ${heroNames.joinToString(", ")}."
                AppLanguage.ZH -> "已检测英雄：${heroNames.joinToString(", ")}。"
                AppLanguage.DE -> "Erkannte Helden: ${heroNames.joinToString(", ")}."
                AppLanguage.EN -> "Detected heroes: ${heroNames.joinToString(", ")}."
                AppLanguage.IT -> "Detected heroes: ${heroNames.joinToString(", ")}."
                AppLanguage.JA -> "検出された英雄：${heroNames.joinToString(", ")}。"
                AppLanguage.KO -> "감지된 영웅: ${heroNames.joinToString(", ")}."
            }
        } else {
            noHeroesWarning(language)
        }

        return TacticalAdviceResult(
            mode = mode.apiId,
            language = language.code,
            generatedAt = nowIso,
            generatedAtIso = nowIso,
            synthese = synthText,
            compositionRecommandee = compText,
            recommandations = recommendations,
            informationsIncertaines = buildList {
                add(
                    when (language) {
                        AppLanguage.FR -> "MODE DE SECOURS : conseils génériques issus de guides externes. Leur pertinence pour votre événement, votre serveur et vos héros n'est pas vérifiée. Ne les prenez pas comme une composition optimale garantie."
                        AppLanguage.TR -> "YEDEK MOD: Harici rehberlerden alınan genel tavsiyeler. Etkinliğiniz, sunucunuz ve kahramanlarınız için uygunluğu doğrulanmadı; garantili en iyi dizilim olarak kabul etmeyin."
                        AppLanguage.RU -> "РЕЗЕРВНЫЙ РЕЖИМ: общие советы из внешних руководств. Их соответствие вашему событию, серверу и героям не проверено. Не считайте их гарантированно оптимальным составом."
                        AppLanguage.ZH -> "备用模式：建议来自外部攻略的通用信息，尚未验证是否适用于当前活动、服务器和英雄。请勿将其视为保证最优阵容。"
                        AppLanguage.DE -> "ERSATZMODUS: Allgemeine Hinweise aus externen Guides. Die Eignung für Ihr Event, Ihren Server und Ihre Helden wurde nicht geprüft. Nicht als garantiert optimale Aufstellung verstehen."
                        AppLanguage.EN -> "FALLBACK MODE: Generic advice from external guides. Compatibility with your event, server and heroes has not been verified. Do not treat this as a guaranteed optimal lineup."
                        AppLanguage.IT -> "FALLBACK MODE: Generic advice from external guides. Compatibility with your event, server and heroes has not been verified. Do not treat this as a guaranteed optimal lineup."
                        AppLanguage.JA -> "代替モード：外部ガイドに基づく一般的な助言です。現在のイベント、サーバー、英雄との適合性は確認されていません。最適編成を保証するものではありません。"
                        AppLanguage.KO -> "대체 모드: 외부 가이드에서 가져온 일반 조언입니다. 현재 이벤트, 서버 및 영웅과의 적합성은 확인되지 않았습니다. 최적 편성으로 보장되지 않습니다."
                    }
                )
                if (heroNames.isEmpty()) add(noHeroesWarning(language))
                if (robots.isNotEmpty()) add(
                    when (language) {
                        AppLanguage.FR -> "Mode de secours : les robots du profil sont enregistrés, mais leurs bonus ne peuvent pas être classés de façon fiable sans analyse des règles de l’événement. Aucune recommandation robot personnalisée n’est inventée."
                        AppLanguage.TR -> "Yedek mod: profil robotları kaydedildi, ancak etkinlik kuralları analiz edilmeden güvenilir biçimde sıralanamaz."
                        AppLanguage.RU -> "Резервный режим: роботы профиля сохранены, но без анализа правил события их нельзя надежно ранжировать."
                        AppLanguage.ZH -> "备用模式：已保存档案中的机器人，但未分析活动规则前无法可靠排序。"
                        AppLanguage.DE -> "Ersatzmodus: Profil-Roboter sind gespeichert, können ohne Analyse der Eventregeln aber nicht zuverlässig bewertet werden."
                        AppLanguage.EN -> "Fallback mode: profile robots are saved, but cannot be reliably ranked without analyzing the event rules."
                        AppLanguage.IT -> "Fallback mode: profile robots are saved, but cannot be reliably ranked without analyzing the event rules."
                        AppLanguage.JA -> "代替モード：プロフィールのロボットは保存されていますが、イベントルールを分析しない限り、信頼できる順位付けはできません。"
                        AppLanguage.KO -> "대체 모드: 프로필 로봇은 저장되어 있지만 이벤트 규칙을 분석하지 않으면 신뢰할 수 있게 순위를 정할 수 없습니다."
                    }
                )
            },
            sources = sources,
            geminiWarning = null
        )
    }

    private fun extractPostImageUrl(postObj: JsonObject, contentHtml: String): String? {
        runCatching {
            val embedded = postObj["_embedded"] as? JsonObject
            val mediaArr = embedded?.get("wp:featuredmedia") as? JsonArray
            val firstMedia = mediaArr?.firstOrNull() as? JsonObject
            if (firstMedia != null) {
                val sizes = firstMedia["media_details"]
                    ?.let { it as? JsonObject }
                    ?.get("sizes")
                    ?.let { it as? JsonObject }

                val candidates = listOf("lojxlab-card", "medium_large", "large", "medium")
                for (key in candidates) {
                    val sizeUrl = (sizes?.get(key) as? JsonObject)
                        ?.get("source_url")
                        ?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                        ?.contentOrNull
                    if (!sizeUrl.isNullOrBlank() && sizeUrl.startsWith("http")) return sizeUrl
                }

                val fallbackUrl = (firstMedia["source_url"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull
                if (!fallbackUrl.isNullOrBlank() && fallbackUrl.startsWith("http")) return fallbackUrl
            }
        }

        val imgMatch = Regex("""https?://[^\s"'<>]+\.(?:webp|png|jpg|jpeg)""", RegexOption.IGNORE_CASE)
            .find(contentHtml)
        return imgMatch?.value
    }

    private fun translateSafely(text: String, language: AppLanguage): String {
        if (text.isBlank() || language == AppLanguage.EN) return text
        return runCatching {
            val encoded = URLEncoder.encode(text.take(450), "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${language.code}&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: return text
                if (!resp.isSuccessful || !raw.trimStart().startsWith("[")) return text
                val outer = json.parseToJsonElement(raw).jsonArray
                val segments = outer.firstOrNull()?.jsonArray ?: return text
                val translated = buildString {
                    for (seg in segments) {
                        val part = (seg as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull
                        if (part != null) append(part)
                    }
                }.trim()
                translated.ifBlank { text }
            }
        }.getOrDefault(text)
    }

    private fun noHeroesWarning(lang: AppLanguage): String = when (lang) {
        AppLanguage.FR -> "Aucun héros scanné : appuyez sur « Analyser l’écran » sur votre page Héros."
        AppLanguage.TR -> "Henüz kahraman taranmadı: Kahramanlar ekranında « Ekranı Tara » butonuna basın."
        AppLanguage.RU -> "Герои ещё не отсканированы: нажмите « Сканировать » на экране героев."
        AppLanguage.ZH -> "暂未扫描英雄：请在英雄界面点击「扫描屏幕」。"
        AppLanguage.DE -> "Noch keine Helden gescannt: Tippe auf der Heldenseite auf « Scannen »."
        AppLanguage.EN -> "No heroes scanned yet: tap « Scan screen » on your Heroes screen."
        AppLanguage.IT -> "No heroes scanned yet: tap « Scan screen » on your Heroes screen."
        AppLanguage.JA -> "英雄はまだスキャンされていません。英雄画面で「画面を分析」をタップしてください。"
        AppLanguage.KO -> "아직 영웅을 스캔하지 않았습니다. 영웅 화면에서 ‘화면 분석’을 누르세요."
    }

    private fun cleanHtml(input: String): String =
        input
            .replace(Regex("<[^>]*>"), " ")
            .replace("&#8217;", "'")
            .replace("&#8211;", "–")
            .replace("&#038;", "&")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()

    @Serializable
    private data class AnalyzeWrapper(
        val analysis: ScreenshotAnalysis,
        val analyzedAt: String
    )

    @Serializable
    private data class AdviceWrapper(
        val advice: TacticalAdviceResult
    )

    @Serializable
    private data class AdviceRequestPayload(
        val mode: String,
        val language: String,
        val playerRole: String,
        val playerRoleLabel: String,
        val heroes: List<HeroRecord>,
        val powerText: String? = null,
        val robots: List<RobotRecord> = emptyList()
    )
}

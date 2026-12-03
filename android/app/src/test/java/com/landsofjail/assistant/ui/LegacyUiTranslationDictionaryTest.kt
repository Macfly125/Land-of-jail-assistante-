package com.landsofjail.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LegacyUiTranslationDictionaryTest {
    private fun sourceText(): String {
        val relativePath = "src/main/java/com/landsofjail/assistant/ui/LandsOfJailApp.kt"
        val candidates = listOf(File(relativePath), File("android/app/$relativePath"))
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Cannot locate LandsOfJailApp.kt for localization audit")
    }

    @Test
    fun everyLegacyUiDictionaryEntryHasBaseLanguagesAndOptionalJapaneseKorean() {
        val source = sourceText()
        val start = source.indexOf("val dictionary = mapOf(")
        assertTrue("Legacy UI dictionary must exist", start >= 0)
        val end = source.indexOf("\n    )\n    var translated", start)
        assertTrue("Legacy UI dictionary must have a closing boundary", end > start)

        val entries = source.substring(start, end)
            .lineSequence()
            .filter { it.contains("to listOf(") }
            .toList()

        assertEquals("All 143 legacy strings must remain covered", 143, entries.size)
        entries.forEachIndexed { index, line ->
            val listStart = line.indexOf("to listOf(") + "to listOf(".length
            val values = line.substring(listStart).count { it == '"' } / 2
            assertTrue("Dictionary entry $index must contain 7 base languages and optionally JA/KO, found $values", values == 7 || values == 9)
        }
    }

    @Test
    fun everyDynamicFragmentLanguageHasTheSameSixtyOneEntries() {
        val source = sourceText()
        val fragmentsStart = source.indexOf("val fragments = when (language)")
        assertTrue("Dynamic fragment translations must exist", fragmentsStart >= 0)

        listOf(
            "EN" to "AppLanguage.EN -> mapOf(",
            "DE" to "AppLanguage.DE -> mapOf(",
            "TR" to "AppLanguage.TR -> mapOf(",
            "RU" to "AppLanguage.RU -> mapOf(",
            "ZH" to "AppLanguage.ZH -> mapOf(",
            "IT" to "AppLanguage.IT -> mapOf(",
            "JA" to "AppLanguage.JA -> mapOf(",
            "KO" to "AppLanguage.KO -> mapOf("
        ).forEach { (language, marker) ->
            val start = source.indexOf(marker, fragmentsStart)
            assertTrue("$language fragment map must exist", start >= 0)
            val open = source.indexOf("(", start)
            var depth = 0
            var quote = false
            var escaped = false
            var close = -1
            for (index in open until source.length) {
                val char = source[index]
                if (quote) {
                    if (escaped) escaped = false
                    else if (char.code == 92) escaped = true
                    else if (char == '"') quote = false
                    continue
                }
                if (char == '"') quote = true
                else if (char == '(') depth++
                else if (char == ')' && --depth == 0) {
                    close = index
                    break
                }
            }
            assertTrue("$language fragment map must close", close > open)
            val block = source.substring(open + 1, close)
            var pairCount = 0
            var inString = false
            var escapedValue = false
            for (index in block.indices) {
                val char = block[index]
                if (inString) {
                    if (escapedValue) escapedValue = false
                    else if (char.code == 92) escapedValue = true
                    else if (char == '"') inString = false
                } else if (char == '"') {
                    inString = true
                } else if (block.startsWith(" to ", index)) {
                    pairCount++
                }
            }
            assertEquals("$language must have all 61 dynamic fragments", 61, pairCount)
        }
    }

    @Test
    fun japaneseAndKoreanCoverAllLegacyDictionaryValues() {
        val source = sourceText()
        val dictionaryStart = source.indexOf("val dictionary = mapOf(")
        val dictionaryEnd = source.indexOf("\n    )\n    var translated", dictionaryStart)
        assertTrue(dictionaryStart >= 0 && dictionaryEnd > dictionaryStart)
        val englishValues = source.substring(dictionaryStart, dictionaryEnd)
            .lineSequence()
            .mapNotNull { line ->
                Regex("""to listOf\("([^"]*)",\s*"([^"]*)""")
                    .find(line)?.groupValues?.get(2)
            }
        assertEquals(143, englishValues.count())

        val nativeStart = source.indexOf("val nativeUi = when (language)")
        val japaneseStart = source.indexOf("AppLanguage.JA -> mapOf(", nativeStart)
        val koreanStart = source.indexOf("AppLanguage.KO -> mapOf(", japaneseStart)
        val nativeEnd = source.indexOf("else -> emptyMap()", koreanStart)
        assertTrue(nativeStart >= 0 && japaneseStart > nativeStart && koreanStart > japaneseStart && nativeEnd > koreanStart)
        val japanese = source.substring(japaneseStart, koreanStart)
        val korean = source.substring(koreanStart, nativeEnd)
        englishValues.forEach { value ->
            val entryPrefix = "\"$value\" to \""
            assertTrue("Japanese translation missing for: $value", japanese.contains(entryPrefix))
            assertTrue("Korean translation missing for: $value", korean.contains(entryPrefix))
        }
    }

    @Test
    fun FrenchItalianAndRussianBuildingNamesAreLocalizedForProgressionCatalog() {
        val fr = com.landsofjail.assistant.model.AppLanguage.FR
        val it = com.landsofjail.assistant.model.AppLanguage.IT
        val ru = com.landsofjail.assistant.model.AppLanguage.RU

        assertEquals("Local technique", localizedBuildingName(fr, "utility_room"))
        assertEquals("Locale tecnico", localizedBuildingName(it, "utility_room"))
        assertEquals("Техническое помещение", localizedBuildingName(ru, "utility_room"))
        assertEquals("Salle de garde", localizedBuildingName(fr, "guard_room"))
        assertEquals("Sala di guardia", localizedBuildingName(it, "guard_room"))
        assertEquals("Караульное помещение", localizedBuildingName(ru, "guard_room"))
        assertEquals("Poste médical", localizedBuildingName(fr, "medical_station"))
        assertEquals("Postazione medica", localizedBuildingName(it, "medical_station"))
        assertEquals("Медицинский пункт", localizedBuildingName(ru, "medical_station"))
        assertEquals("Terrain de jeu", localizedBuildingName(fr, "playground"))
        assertEquals("Parco giochi", localizedBuildingName(it, "playground"))
        assertEquals("Игровая площадка", localizedBuildingName(ru, "playground"))
        assertEquals("Bureau du directeur", localizedBuildingName(fr, "wardens_office"))
        assertEquals("Ufficio del direttore", localizedBuildingName(it, "wardens_office"))
        assertEquals("Кабинет начальника", localizedBuildingName(ru, "wardens_office"))
    }

    @Test
    fun japaneseAndKoreanCaptureResourceAndEquipmentLabelsAreNative() {
        assertEquals("英雄", localizedCaptureCategory(com.landsofjail.assistant.model.AppLanguage.JA, "heroes"))
        assertEquals("영웅", localizedCaptureCategory(com.landsofjail.assistant.model.AppLanguage.KO, "heroes"))
        assertEquals("建物", localizedCaptureCategory(com.landsofjail.assistant.model.AppLanguage.JA, "buildings"))
        assertEquals("건물", localizedCaptureCategory(com.landsofjail.assistant.model.AppLanguage.KO, "buildings"))
        assertEquals("装備EXP", localizedResourceName(com.landsofjail.assistant.model.AppLanguage.JA, "Equipment EXP"))
        assertEquals("장비 경험치", localizedResourceName(com.landsofjail.assistant.model.AppLanguage.KO, "Equipment EXP"))
        assertEquals("武器", localizedEquipmentPiece(com.landsofjail.assistant.model.AppLanguage.JA, "Weapon"))
        assertEquals("무기", localizedEquipmentPiece(com.landsofjail.assistant.model.AppLanguage.KO, "Weapon"))
    }

    @Test
    fun japaneseAndKoreanDynamicProgressAndRobotLabelsKeepTheirValues() {
        val ja = com.landsofjail.assistant.model.AppLanguage.JA
        val ko = com.landsofjail.assistant.model.AppLanguage.KO

        assertEquals("• 次の建物目標：レベル 18", localizedDynamicUiText(ja, "• Prochain objectif bâtiment : niveau 18", "• Next building objective: level 18"))
        assertEquals("• 다음 건물 목표: 레벨 18", localizedDynamicUiText(ko, "• Prochain objectif bâtiment : niveau 18", "• Next building objective: level 18"))
        assertEquals("前提条件：QG 17", localizedDynamicUiText(ja, "Prérequis : QG 17", "Prerequisites: HQ 17"))
        assertEquals("선행 조건: QG 17", localizedDynamicUiText(ko, "Prérequis : QG 17", "Prerequisites: HQ 17"))
        assertEquals("ボーナス：+10% attaque", localizedDynamicUiText(ja, "Bonus : +10% attaque", "Bonus: +10% attack"))
        assertEquals("보너스: +10% attaque", localizedDynamicUiText(ko, "Bonus : +10% attaque", "Bonus: +10% attack"))
        assertEquals("スキル：War / Arrest", localizedDynamicUiText(ja, "Compétences : War / Arrest", "Skills: War / Arrest"))
        assertEquals("스킬: War / Arrest", localizedDynamicUiText(ko, "Compétences : War / Arrest", "Skills: War / Arrest"))
        assertEquals("不足：1 200", localizedDynamicUiText(ja, "Manquants : 1 200", "Missing: 1,200"))
        assertEquals("부족: 1 200", localizedDynamicUiText(ko, "Manquants : 1 200", "Missing: 1,200"))
        assertEquals("コスト：500 チップ · 不足：20", localizedDynamicUiText(ja, "Coût : 500 puces · Manquantes : 20", "Cost: 500 chips · Missing: 20"))
        assertEquals("비용: 500 칩 · 부족: 20", localizedDynamicUiText(ko, "Coût : 500 puces · Manquantes : 20", "Cost: 500 chips · Missing: 20"))
        assertEquals("必要数：100 · 不足：25", localizedDynamicUiText(ja, "Requis : 100 · Manquant : 25", "Required: 100 · Missing: 25"))
        assertEquals("필요량: 100 · 부족: 25", localizedDynamicUiText(ko, "Requis : 100 · Manquant : 25", "Required: 100 · Missing: 25"))
        assertEquals("役割：R4", localizedDynamicUiText(ja, "Rôle : R4", "Role: R4"))
        assertEquals("역할: R4", localizedDynamicUiText(ko, "Rôle : R4", "Role: R4"))
        assertEquals("동기화가 중단되었습니다: réseau indisponible", localizedDynamicUiText(ko, "Synchronisation interrompue : réseau indisponible", "Sync interrupted: network unavailable"))
    }

    @Test
    fun italianLegacyFallbackNeverSelectsTheEnglishValue() {
        val source = sourceText()
        assertFalse(source.contains("if (language == AppLanguage.IT) dictionary[source]?.getOrNull(1)"))
    }
    @Test
    fun japaneseAndKoreanDynamicUiMessagesKeepTheirValuesAndTranslateLabels() {
        val ja = com.landsofjail.assistant.model.AppLanguage.JA
        val ko = com.landsofjail.assistant.model.AppLanguage.KO
        assertEquals("レベル 17", localizedDynamicUiText(ja, "Niveau 17", "Level 17"))
        assertEquals("레벨 17", localizedDynamicUiText(ko, "Niveau 17", "Level 17"))
        assertEquals("戦力 125000", localizedDynamicUiText(ja, "Puissance 125000", "Power 125000"))
        assertEquals("전투력 125000", localizedDynamicUiText(ko, "Puissance 125000", "Power 125000"))
        assertEquals("ログイン中：player@example.com", localizedDynamicUiText(ja, "Connecté avec : player@example.com", "Signed in: player@example.com"))
        assertEquals("로그인 계정: player@example.com", localizedDynamicUiText(ko, "Connecté avec : player@example.com", "Signed in: player@example.com"))
        assertEquals("Level 17", localizedDynamicUiText(com.landsofjail.assistant.model.AppLanguage.EN, "Niveau 17", "Level 17"))
        assertEquals("Texte dynamique non répertorié", localizedDynamicUiText(com.landsofjail.assistant.model.AppLanguage.IT, "Texte dynamique non répertorié", "Unlisted dynamic text"))
        assertEquals("Texte dynamique non répertorié", localizedDynamicUiText(com.landsofjail.assistant.model.AppLanguage.RU, "Texte dynamique non répertorié", "Unlisted dynamic text"))
        assertEquals("Unknown message", localizedDynamicUiText(ja, "Texte non répertorié", "Unknown message"))
        assertEquals("Lv. 9", localizedDynamicUiText(ja, "Niv. 9", "Lv. 9"))
        assertEquals("레벨 9", localizedDynamicUiText(ko, "Niv. 9", "Lv. 9"))
        assertEquals("キュー完了（100%）：3件のキャプチャを解析しました", localizedDynamicUiText(ja, "File terminée (100 %) : 3 capture(s) analysée(s)", "Queue complete (100%): 3 captures analyzed"))
        assertEquals("대기열 완료(100%): 캡처 3개 분석 완료", localizedDynamicUiText(ko, "File terminée (100 %) : 3 capture(s) analysée(s)", "Queue complete (100%): 3 captures analyzed"))
        assertEquals("キャプチャ解析完了（ヒーロー5人、ロボット2体、資源4種）", localizedDynamicUiText(ja, "Capture analysée 100 % (5 héros, 2 robot(s), 4 ressource(s))", "Capture analyzed 100% (5 heroes, 2 robots, 4 resources)"))
        assertEquals("캡처 분석 완료(영웅 5명, 로봇 2개, 자원 4종)", localizedDynamicUiText(ko, "Capture analysée 100 % (5 héros, 2 robot(s), 4 ressource(s))", "Capture analyzed 100% (5 heroes, 2 robots, 4 resources)"))
        assertEquals("本部／刑務所レベルを測定", localizedDynamicUiText(ja, "Niveau du QG / prison à mesurer", "HQ / prison level to measure"))
        assertEquals("본부 / 감옥 레벨 측정", localizedDynamicUiText(ko, "Niveau du QG / prison à mesurer", "HQ / prison level to measure"))
        assertEquals("推定コスト／前提条件：ゲーム内で確認してください。", localizedDynamicUiText(ja, "Coûts / prérequis estimés : à confirmer dans le jeu.", "Estimated costs / prerequisites: confirm in game."))
        assertEquals("예상 비용 / 선행 조건: 게임에서 확인하세요.", localizedDynamicUiText(ko, "Coûts / prérequis estimés : à confirmer dans le jeu.", "Estimated costs / prerequisites: confirm in game."))
        assertEquals("• 建物目標：現在の資料に記載された最大レベル（30）。", localizedDynamicUiText(ja, "• Objectif bâtiment : niveau maximum actuellement référencé (30).", "• Building target: currently documented maximum level (30)."))
        assertEquals("• 건물 목표: 현재 자료에 기록된 최대 레벨(30).", localizedDynamicUiText(ko, "• Objectif bâtiment : niveau maximum actuellement référencé (30).", "• Building target: currently documented maximum level (30)."))
        assertEquals("JoueurAをR5に任命しますか？あなたのランクは自動的にR4になります。", localizedDynamicUiText(ja, "Confirmer que JoueurA devient R5 ? Ton propre rang passera automatiquement à R4.", "Confirm JoueurA becomes R5? Your own rank will automatically change to R4."))
        assertEquals("キュー完了（100%）：3件のキャプチャを解析しました", localizedDynamicUiText(ja, "File terminée (100 %) : 3 capture(s) analysée(s)", "Queue complete: 3 captures analysed"))
        assertEquals("캡처 분석 완료(영웅 5명, 로봇 2개, 자원 4종)", localizedDynamicUiText(ko, "Capture analysée 100 % (5 héros, 2 robot(s), 4 ressource(s))", "Capture analysed 100% (5 heroes, 2 robots, 4 resources)"))
        assertEquals("確認を保存しました：3/5。", localizedDynamicUiText(ja, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("확인이 저장되었습니다: 3/5.", localizedDynamicUiText(ko, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("ログインしました。同盟「YRo」のR4/R5に申請を送信しました。", localizedDynamicUiText(ja, "Compte connecté. Demande envoyée aux R4/R5 de YRo.", "Signed in. Request sent to YRo R4/R5."))
        assertEquals("로그인되었습니다. 동맹 'YRo'의 R4/R5에게 신청을 보냈습니다.", localizedDynamicUiText(ko, "Compte connecté. Demande envoyée aux R4/R5 de YRo.", "Signed in. Request sent to YRo R4/R5."))
    }

    @Test
    fun germanTurkishAndChineseDynamicMessagesAreLocalized() {
        val de = com.landsofjail.assistant.model.AppLanguage.DE
        val tr = com.landsofjail.assistant.model.AppLanguage.TR
        val zh = com.landsofjail.assistant.model.AppLanguage.ZH

        assertEquals("Stufe 17", localizedDynamicUiText(de, "Niveau 17", "Level 17"))
        assertEquals("Seviye 17", localizedDynamicUiText(tr, "Niveau 17", "Level 17"))
        assertEquals("等级 17", localizedDynamicUiText(zh, "Niveau 17", "Level 17"))
        assertEquals("Kampfkraft 125000", localizedDynamicUiText(de, "Puissance 125000", "Power 125000"))
        assertEquals("Güç 125000", localizedDynamicUiText(tr, "Puissance 125000", "Power 125000"))
        assertEquals("战力 125000", localizedDynamicUiText(zh, "Puissance 125000", "Power 125000"))
        assertEquals("Bestätigung gespeichert: 3/5.", localizedDynamicUiText(de, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("Onay kaydedildi: 3/5.", localizedDynamicUiText(tr, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("确认已保存：3/5。", localizedDynamicUiText(zh, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("Angemeldet als: player@example.com", localizedDynamicUiText(de, "Connecté avec : player@example.com", "Signed in: player@example.com"))
        assertEquals("Bağlı hesap: player@example.com", localizedDynamicUiText(tr, "Connecté avec : player@example.com", "Signed in: player@example.com"))
        assertEquals("登录账号：player@example.com", localizedDynamicUiText(zh, "Connecté avec : player@example.com", "Signed in: player@example.com"))
        assertEquals("Level 17", localizedDynamicUiText(com.landsofjail.assistant.model.AppLanguage.EN, "Niveau 17", "Level 17"))
    }

    @Test
    fun japaneseAndKoreanUiDictionaryDuplicatesNeverConflict() {
        val source = sourceText()
        val functionStart = source.indexOf("internal fun localizedUiText(")
        val japaneseStart = source.indexOf("AppLanguage.JA -> mapOf(", functionStart)
        val koreanStart = source.indexOf("AppLanguage.KO -> mapOf(", japaneseStart)
        val dictionaryEnd = source.indexOf("\n    )", koreanStart)
        assertTrue(functionStart >= 0 && japaneseStart > functionStart && koreanStart > japaneseStart && dictionaryEnd > koreanStart)
        val dictionaries = listOf(
            "Japanese" to source.substring(japaneseStart, koreanStart),
            "Korean" to source.substring(koreanStart, dictionaryEnd)
        )
        val pairPattern = Regex("\\\"((?:\\\\.|[^\\\"\\\\])*)\\\"\\s+to\\s+\\\"((?:\\\\.|[^\\\"\\\\])*)\\\"")
        dictionaries.forEach { (language, block) ->
            val grouped = pairPattern.findAll(block).groupBy({ it.groupValues[1] }, { it.groupValues[2] })
            grouped.forEach { (key, values) ->
                assertEquals("$language has conflicting translations for $key", 1, values.distinct().size)
            }
        }
    }


    @Test
    fun japaneseAndKoreanAllianceMessagesAndRosterLabelsAreTranslated() {
        val source = sourceText()
        val functionStart = source.indexOf("internal fun localizedUiText(")
        val japaneseStart = source.indexOf("AppLanguage.JA -> mapOf(", functionStart)
        val koreanStart = source.indexOf("AppLanguage.KO -> mapOf(", japaneseStart)
        val dictionaryEnd = source.indexOf("\n    )", koreanStart)
        assertTrue(functionStart >= 0 && japaneseStart > functionStart && koreanStart > japaneseStart && dictionaryEnd > koreanStart)
        val japanese = source.substring(japaneseStart, koreanStart)
        val korean = source.substring(koreanStart, dictionaryEnd)
        val keys = listOf(
            "Des modèles prêts à copier dans le chat du jeu. Tu peux les charger, les modifier et conserver les couleurs BBCode ainsi que les dessins ASCII.",
            "Copier",
            "Messages importants · R4 / R5",
            "Les R4 et R5 peuvent publier les consignes importantes de l'alliance. Les messages sont conservés dans le cloud et visibles par les membres. Seul le R5 ou le développeur de l'application peut les supprimer.",
            "Titre de l'annonce",
            "Catégorie : ",
            "Événement",
            "Guerre",
            "Règles",
            "Général",
            "Épingler en haut de la liste",
            "Nouveau message important",
            "Écris une consigne à conserver…",
            "Charger le message modèle de la Cage",
            "Enregistrement…",
            "Enregistrer le message",
            "Lecture seule : la publication est réservée aux R4 et R5 confirmés par le serveur.",
            "Messages actualisés.",
            "Actualiser les messages",
            "Aucun message enregistré pour le moment.",
            "Message copié dans le presse-papiers.",
            "Message désépinglé.",
            "Message épinglé en haut.",
            "Désépingler",
            "Épingler",
            "Message supprimé.",
            "Espace Alliance",
            "Ton profil vient de ton compte. Consulte le roster et prépare les événements avec les capacités de tes membres.",
            "Roster de l'alliance",
            "Ajouter un membre au roster",
            "Demande à un R4/R5 d'ajouter les profils des membres.",
            "Chargement de la liste…",
            "Actualiser depuis le cloud",
            "Vérification collaborative des profils",
            "Deux membres distincts valident un profil. Maximum cinq confirmations par version du profil.",
            "Vérifié",
            "Profil absent",
            "Aucun profil synchronisé à vérifier.",
            "Ta confirmation était déjà enregistrée.",
            "Confirmation enregistrée, mais actualisation impossible. Réessaie de recharger la liste.",
            "Déjà confirmé par toi",
            "Maximum atteint",
            "Confirmer ce profil",
            "Simulateur de performance",
            "Compare les profils disponibles et propose une répartition des rôles. Les données manquantes ne sont pas inventées."
        )
        keys.forEach { key ->
            assertTrue("Japanese alliance translation missing for: $key", japanese.contains("\"$key\" to"))
            assertTrue("Korean alliance translation missing for: $key", korean.contains("\"$key\" to"))
        }
    }



    @Test
    fun frenchItalianAndRussianDynamicLabelsStayInTheSelectedLanguage() {
        val fr = com.landsofjail.assistant.model.AppLanguage.FR
        val it = com.landsofjail.assistant.model.AppLanguage.IT
        val ru = com.landsofjail.assistant.model.AppLanguage.RU

        assertEquals("Niveau 17", localizedDynamicUiText(fr, "Niveau 17", "Level 17"))
        assertEquals("Livello 17", localizedDynamicUiText(it, "Niveau 17", "Level 17"))
        assertEquals("Уровень 17", localizedDynamicUiText(ru, "Niveau 17", "Level 17"))
        assertEquals("Puissance 125000", localizedDynamicUiText(fr, "Puissance 125000", "Power 125000"))
        assertEquals("Potenza 125000", localizedDynamicUiText(it, "Puissance 125000", "Power 125000"))
        assertEquals("Мощность 125000", localizedDynamicUiText(ru, "Puissance 125000", "Power 125000"))
        assertEquals("Livello QG / prigione da rilevare", localizedDynamicUiText(it, "Niveau du QG / prison à mesurer", "HQ / prison level to measure"))
        assertEquals("Уровень штаба / тюрьмы для определения", localizedDynamicUiText(ru, "Niveau du QG / prison à mesurer", "HQ / prison level to measure"))
        assertEquals("Resistenza", localizedResourceName(it, "Stamina"))
        assertEquals("Resistenza", localizedResourceName(it, "Endurance"))
        assertEquals("EXP equipaggiamento", localizedResourceName(it, "Equipment EXP"))
        assertEquals("Выносливость", localizedResourceName(ru, "Stamina"))
        assertEquals("Опыт снаряжения", localizedResourceName(ru, "Equipment EXP"))
        assertEquals("• Prossimo obiettivo edificio: livello 18", localizedDynamicUiText(it, "• Prochain objectif bâtiment : niveau 18", "• Next building objective: level 18"))
        assertEquals("• Следующая цель здания: уровень 18", localizedDynamicUiText(ru, "• Prochain objectif bâtiment : niveau 18", "• Next building objective: level 18"))
        assertEquals("Prerequisiti: QG 17", localizedDynamicUiText(it, "Prérequis : QG 17", "Prerequisites: HQ 17"))
        assertEquals("Требования: штаб 17", localizedDynamicUiText(ru, "Prérequis : QG 17", "Prerequisites: HQ 17"))
        assertEquals("Mancanti: 1 200", localizedDynamicUiText(it, "Manquants : 1 200", "Missing: 1,200"))
        assertEquals("Не хватает: 1 200", localizedDynamicUiText(ru, "Manquants : 1 200", "Missing: 1,200"))
        assertEquals("Sincronizzazione interrotta: rete non disponibile", localizedDynamicUiText(it, "Synchronisation interrompue : rete non disponibile", "Sync interrupted: network unavailable"))
        assertEquals("Синхронизация прервана: сеть недоступна", localizedDynamicUiText(ru, "Synchronisation interrompue : сеть недоступна", "Sync interrupted: network unavailable"))
        assertEquals("Coda completata (100%): analizzate 3 acquisizioni", localizedDynamicUiText(it, "File terminée (100 %) : 3 capture(s) analysée(s)", "Queue complete (100%): 3 captures analyzed"))
        assertEquals("Очередь завершена (100%): проанализировано снимков: 3", localizedDynamicUiText(ru, "File terminée (100 %) : 3 capture(s) analysée(s)", "Queue complete (100%): 3 captures analyzed"))
        assertEquals("Conferma registrata: 3/5.", localizedDynamicUiText(it, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("Подтверждение сохранено: 3/5.", localizedDynamicUiText(ru, "Confirmation enregistrée : 3/5.", "Confirmation saved: 3/5."))
        assertEquals("Level 17", localizedDynamicUiText(com.landsofjail.assistant.model.AppLanguage.EN, "Niveau 17", "Level 17"))
    }

    @Test
    fun forticladAndHyperalloyResourcesAreLocalizedInPriorityLanguages() {
        val fr = com.landsofjail.assistant.model.AppLanguage.FR
        val it = com.landsofjail.assistant.model.AppLanguage.IT
        val ru = com.landsofjail.assistant.model.AppLanguage.RU

        assertEquals("Forticlad", localizedResourceName(fr, "Forticlad"))
        assertEquals("Forticlad", localizedResourceName(it, "Forticlad"))
        assertEquals("Фортиклад", localizedResourceName(ru, "Forticlad"))
        assertEquals("Hyperalliage", localizedResourceName(fr, "Hyperalloy"))
        assertEquals("Iperlega", localizedResourceName(it, "Hyperalloy"))
        assertEquals("Гиперсплав", localizedResourceName(ru, "Hyperalloy"))
        assertEquals("Iperlega", localizedResourceName(it, "Hyperalliage"))
    }


    @Test
    fun japaneseAndKoreanDynamicFragmentsAreNativeRatherThanEnglish() {
        val ja = com.landsofjail.assistant.model.AppLanguage.JA
        val ko = com.landsofjail.assistant.model.AppLanguage.KO

        assertEquals("追跡中のヒーロー： Ada", localizedAppText("Héros suivis : Ada", ja))
        assertEquals("추적 중인 영웅: Ada", localizedAppText("Héros suivis : Ada", ko))
        assertEquals("資源： Food", localizedAppText("Ressources : Food", ja))
        assertEquals("자원: Food", localizedAppText("Ressources : Food", ko))
        assertEquals("現在の戦力： 8M", localizedAppText("Puissance actuelle : 8M", ja))
        assertEquals("현재 전투력: 8M", localizedAppText("Puissance actuelle : 8M", ko))
        assertEquals("装備", localizedAppText("Équipement", ja))
        assertEquals("장비", localizedAppText("Équipement", ko))
        assertEquals("更新中…", localizedAppText("Mise à jour…", ja))
        assertEquals("업데이트 중…", localizedAppText("Mise à jour…", ko))
        assertEquals("このコードで参加", localizedAppText("Rejoindre avec ce code", ja))
        assertEquals("이 코드로 가입", localizedAppText("Rejoindre avec ce code", ko))
    }

    @Test
    fun japaneseAndKoreanOnboardingAndCaptureSettingsAreLocalized() {
        val ja = com.landsofjail.assistant.model.AppLanguage.JA
        val ko = com.landsofjail.assistant.model.AppLanguage.KO
        assertEquals("キャプチャ設定", localizedAppText("Réglages capture", ja))
        assertEquals("캡처 설정", localizedAppText("Réglages capture", ko))
        assertEquals("ようこそ · プレイヤー登録", localizedAppText("Bienvenue · Inscription joueur", ja))
        assertEquals("환영합니다 · 플레이어 등록", localizedAppText("Bienvenue · Inscription joueur", ko))
        assertEquals("ゲーム内プレイヤー名", localizedAppText("Pseudo dans le jeu", ja))
        assertEquals("게임 내 닉네임", localizedAppText("Pseudo dans le jeu", ko))
        assertEquals("サーバー（例：311）", localizedAppText("Serveur (ex. 311)", ja))
        assertEquals("서버(예: 311)", localizedAppText("Serveur (ex. 311)", ko))
        assertEquals("同盟の略称／タグ", localizedAppText("Initiales / tag de l'alliance", ja))
        assertEquals("동맹 약칭 / 태그", localizedAppText("Initiales / tag de l'alliance", ko))
        assertEquals("保存して続行", localizedAppText("Enregistrer et continuer", ja))
        assertEquals("저장 후 계속", localizedAppText("Enregistrer et continuer", ko))
        assertEquals("使用状況へのアクセスを許可", localizedAppText("Autoriser Statistiques d'utilisation", ja))
        assertEquals("사용 정보 액세스 허용", localizedAppText("Autoriser Statistiques d'utilisation", ko))
    }

}

package com.landsofjail.assistant.ocr

import com.landsofjail.assistant.model.RobotCatalog
import com.landsofjail.assistant.model.RobotRecord
import com.landsofjail.assistant.model.findRobotIdentityMatch
import com.landsofjail.assistant.model.canonicalRobotIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RobotOcrBoundaryTest {
    @Test
    fun readsOnlyExplicitRobotRarityFromItsOwnCard() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Rarity: Legendary
            Level 90
            Ranger
            Rarity: Epic
            Level 60
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        val ranger = result.robots.first { it.nom == "Ranger" }

        assertEquals("Legendary", phantom.rarete)
        assertEquals("Epic", ranger.rarete)
    }


    @Test
    fun extractsEachRobotStatsOnlyFromItsOwnCard() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Level 90
            Power: 125000
            ATK shooters +76%
            Pilote niv. 5
            Compétences du cœur niv. 3
            Ranger
            Level 60
            Power: 80000
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        val ranger = result.robots.first { it.nom == "Ranger" }

        assertEquals("90", phantom.niveau)
        assertEquals("125000", phantom.puissance)
        assertTrue(phantom.bonus.contains("ATK shooters +76%"))
        assertTrue(phantom.competences.contains("Pilote niv. 5"))
        assertTrue(phantom.competences.contains("Compétences du cœur niv. 3"))

        assertEquals("60", ranger.niveau)
        assertEquals("80000", ranger.puissance)
    }

    @Test
    fun doesNotBorrowTheFollowingRobotLevelOrPowerWhenCurrentCardHasNoStats() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Bonus: troop support
            Ranger
            Level 60
            Power: 80000
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        val ranger = result.robots.first { it.nom == "Ranger" }

        assertTrue(phantom.niveau.isBlank())
        assertTrue(phantom.puissance.isBlank())
        assertEquals("60", ranger.niveau)
        assertEquals("80000", ranger.puissance)
    }
    @Test
    fun recognizesRobotNameSplitAcrossTwoOcrLinesWithoutBorrowingNextCard() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom
            Cat
            Rarity: Legendary
            Level 90
            Power: 125000
            ATK shooters +76%
            Pilote niv. 5
            Compétences du cœur niv. 3
            Ranger
            Rarity: Epic
            Level 60
            Power: 80000
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        val ranger = result.robots.first { it.nom == "Ranger" }

        assertEquals(1, result.robots.count { it.nom == "Phantom Cat" })
        assertEquals("Legendary", phantom.rarete)
        assertEquals("90", phantom.niveau)
        assertEquals("125000", phantom.puissance)
        assertTrue(phantom.bonus.contains("ATK shooters +76%"))
        assertTrue(phantom.competences.contains("Pilote niv. 5"))
        assertTrue(phantom.competences.contains("Compétences du cœur niv. 3"))
        assertEquals("Epic", ranger.rarete)
        assertTrue(ranger.bonus.isBlank())
        assertTrue(ranger.competences.isBlank())
        assertEquals("60", ranger.niveau)
        assertEquals("80000", ranger.puissance)
    }


    @Test
    fun recognizesEveryRobotCurrentlyListedInTheRobotCatalog() {
        RobotCatalog.entries.forEach { catalogRobot ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                ${catalogRobot.name}
                Level 42
                Power: 123456
                """.trimIndent()
            )

            val detected = result.robots.firstOrNull {
                canonicalRobotIdentity(it.nom) == canonicalRobotIdentity(catalogRobot.name)
            }
            assertTrue("Robot not recognized by OCR: ${catalogRobot.name}", detected != null)
            assertEquals("42", detected?.niveau)
            assertEquals("123456", detected?.puissance)
        }
    }


    @Test
    fun keepsValiantAndScorpioInCatalogWithoutInventingUnverifiedRobotData() {
        listOf("Valiant", "Scorpio").forEach { name ->
            val entry = RobotCatalog.find(name)
            assertTrue("Missing catalog entry: $name", entry != null)
            assertTrue("Unverified troop type must stay empty: $name", entry?.troopType.isNullOrBlank())
            assertTrue("Unverified level must stay empty: $name", entry?.recommendedLevel.isNullOrBlank())
            assertTrue("Unverified mode must stay empty: $name", entry?.mode.isNullOrBlank())
            assertTrue("Unverified war skill must stay empty: $name", entry?.maxWarSkill.isNullOrBlank())
            assertTrue("Unverified pilot skill must stay empty: $name", entry?.maxPilotSkill.isNullOrBlank())
        }
    }

    @Test
    fun readsRobotRarityLevelAndPowerWithLocalizedLabels() {
        val localizedCards = listOf(
            Triple("Rarete", "Niveau", "Puissance"),
            Triple("Seltenheit", "Stufe", "Kampfkraft"),
            Triple("Nadirlik", "Seviye", "Güç"),
            Triple("Редкость", "Уровень", "Мощь"),
            Triple("稀有度", "等级", "战力"),
            Triple("レアリティ", "レベル", "戦力"),
            Triple("희귀도", "레벨", "전투력"),
            Triple("Rarità", "Livello", "Potenza"),
            Triple("Rarity", "Level", "Power")
        )

        localizedCards.forEach { (rarityLabel, levelLabel, powerLabel) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                $rarityLabel: Legendary
                $levelLabel: 42
                $powerLabel: 123456
                """.trimIndent()
            )
            val robot = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            assertTrue("Robot not detected for labels: $rarityLabel / $levelLabel / $powerLabel", robot != null)
            assertEquals("Legendary", robot?.rarete)
            assertEquals("42", robot?.niveau)
            assertEquals("123456", robot?.puissance)
        }
    }


    @Test
    fun preservesLocalizedRobotRarityValuesWithoutLeakingIntoNextCard() {
        val localizedRarities = listOf(
            "Legendär",
            "Efsanevi",
            "Легендарный",
            "传奇",
            "伝説",
            "전설",
            "Leggendario",
            "Légendaire",
            "Legendary"
        )

        localizedRarities.forEach { rarity ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Rarity: $rarity
                Ranger
                Level 30
                """.trimIndent()
            )
            val phantom = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            val ranger = result.robots.firstOrNull { it.nom == "Ranger" }

            assertEquals("Localized rarity lost: $rarity", rarity, phantom?.rarete)
            assertTrue("Rarity leaked into next card: $rarity", ranger?.rarete.isNullOrBlank())
        }
    }

    @Test
    fun recognizesLocalizedRarityLabelsAndValuesTogether() {
        val localizedRarities = listOf(
            "Rarete" to "Légendaire",
            "Seltenheit" to "Legendär",
            "Nadirlik" to "Efsanevi",
            "Редкость" to "Легендарный",
            "稀有度" to "传奇",
            "レアリティ" to "伝説",
            "희귀도" to "전설",
            "Rarità" to "Leggendario",
            "Rarity" to "Legendary"
        )

        localizedRarities.forEach { (label, rarity) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                $label: $rarity
                Ranger
                Level 30
                """.trimIndent()
            )
            val phantom = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            val ranger = result.robots.firstOrNull { it.nom == "Ranger" }

            assertEquals("Localized label/value lost: $label / $rarity", rarity, phantom?.rarete)
            assertTrue("Localized rarity leaked into next card: $label / $rarity", ranger?.rarete.isNullOrBlank())
        }
    }

    @Test
    fun readsRobotBonusesAndSkillsWithLocalizedLabels() {
        val localizedLabels = listOf(
            Triple("Bonus", "Skills", "ATK shooters +76%"),
            Triple("Boni", "Fähigkeiten", "ATK shooters +76%"),
            Triple("Bonuslar", "Beceriler", "ATK shooters +76%"),
            Triple("Бонус", "Навыки", "ATK shooters +76%"),
            Triple("加成", "技能", "ATK shooters +76%"),
            Triple("ボーナス", "スキル", "ATK shooters +76%"),
            Triple("보너스", "스킬", "ATK shooters +76%"),
            Triple("Bonus", "Abilità", "ATK shooters +76%")
        )

        localizedLabels.forEach { (bonusLabel, skillLabel, bonusValue) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Level 42
                $bonusLabel: $bonusValue
                $skillLabel: Pilot skill level 5
                """.trimIndent()
            )
            val robot = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            assertTrue("Robot not detected for labels: $bonusLabel / $skillLabel", robot != null)
            assertTrue("Bonus missing for label: $bonusLabel; got: ${robot?.bonus}", robot?.bonus?.contains(bonusValue) == true)
            assertTrue("Skill missing for label: $skillLabel; got: ${robot?.competences}", robot?.competences?.contains("Pilot skill level 5") == true)
        }
    }


    @Test
    fun localizedRobotBonusesAndSkillsNeverLeakIntoTheFollowingCard() {
        val localizedLabels = listOf(
            "Bonus" to "Skills",
            "Boni" to "Fähigkeiten",
            "Bonuslar" to "Beceriler",
            "Бонус" to "Навыки",
            "加成" to "技能",
            "ボーナス" to "スキル",
            "보너스" to "스킬",
            "Bonus" to "Abilità"
        )

        localizedLabels.forEach { (bonusLabel, skillLabel) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Level 42
                $bonusLabel: ATK shooters +76%
                $skillLabel: Pilot skill level 5
                Ranger
                Level 30
                """.trimIndent()
            )
            val phantom = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            val ranger = result.robots.firstOrNull { it.nom == "Ranger" }
            assertTrue("Phantom Cat missing for labels: $bonusLabel / $skillLabel", phantom != null)
            assertTrue("Ranger missing for labels: $bonusLabel / $skillLabel", ranger != null)
            assertTrue("Phantom Cat bonus missing for $bonusLabel", phantom?.bonus?.contains("ATK shooters +76%") == true)
            assertTrue("Phantom Cat skill missing for $skillLabel", phantom?.competences?.contains("Pilot skill level 5") == true)
            assertTrue("Bonus leaked to Ranger for $bonusLabel", ranger?.bonus.isNullOrBlank())
            assertTrue("Skill leaked to Ranger for $skillLabel", ranger?.competences.isNullOrBlank())
        }
    }


    @Test
    fun confirmedPortraitDoesNotCreateDuplicateWhenOcrAlreadyReadRobotName() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Hercules Alpha
            Level 60
            """.trimIndent(),
            visualRobotMatches = listOf(
                RobotPortraitMatch(
                    robotId = "hercules-alpha",
                    displayName = "Hercules α",
                    similarity = 1f,
                    runnerUpSimilarity = null,
                    isConfirmed = true,
                    reason = "portrait_correspondance_confirmee"
                )
            )
        )

        val hercules = result.robots.filter { canonicalRobotIdentity(it.nom) == canonicalRobotIdentity("Hercules α") }
        assertEquals(1, hercules.size)
        assertEquals("60", hercules.single().niveau)
        assertEquals("ocr_local", hercules.single().source)
    }

    @Test
    fun robotAliasesResolveToOneCanonicalIdentityWithoutDuplicateCards() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Hercules Alpha
            Level 60
            Chat Fantôme
            Level 90
            Hercules α
            Level 70
            Phantom Cat
            Level 100
            """.trimIndent()
        )

        assertEquals(1, result.robots.count { it.nom == "Hercules α" })
        assertEquals(1, result.robots.count { it.nom == "Phantom Cat" })
        assertEquals("60", result.robots.first { it.nom == "Hercules α" }.niveau)
        assertEquals("90", result.robots.first { it.nom == "Phantom Cat" }.niveau)
    }


    @Test
    fun unknownRobotNamesNormalizeSpacingAndCaseWithoutMergingDifferentRobots() {
        assertEquals(
            canonicalRobotIdentity("Custom Robot"),
            canonicalRobotIdentity("  custom   robot  ")
        )
        assertTrue(
            canonicalRobotIdentity("Robot X") != canonicalRobotIdentity("Robot XY")
        )
    }


    @Test
    fun robotIdentityLookupMatchesExactCanonicalNameAndCanExcludeEditedRecord() {
        val robots = listOf(
            RobotRecord(id = "robot-1", nom = "Hercules α"),
            RobotRecord(id = "robot-2", nom = "Robot XY")
        )

        assertEquals("robot-1", findRobotIdentityMatch(robots, "Hercules Alpha")?.id)
        assertEquals(null, findRobotIdentityMatch(robots, "Hercules Alpha", excludingId = "robot-1"))
        assertEquals(null, findRobotIdentityMatch(robots, "Robot X"))
    }


    @Test
    fun blankRobotNamesNeverMatchBlankInventoryEntries() {
        val robots = listOf(
            RobotRecord(id = "robot-empty", nom = ""),
            RobotRecord(id = "robot-known", nom = "Hercules α")
        )

        assertEquals(null, findRobotIdentityMatch(robots, ""))
        assertEquals(null, findRobotIdentityMatch(robots, "   "))
        assertEquals(null, findRobotIdentityMatch(robots, ""))
    }

    @Test
    fun robotIdentityLookupNormalizesUnicodeAccentsAndWhitespace() {
        val robots = listOf(
            RobotRecord(id = "robot-custom", nom = "Café   Robot")
        )

        assertEquals("robot-custom", findRobotIdentityMatch(robots, "Cafe Robot")?.id)
        assertEquals("robot-custom", findRobotIdentityMatch(robots, "  CAFÉ Robot  ")?.id)
    }

    @Test
    fun robotCardDoesNotBorrowLevelOrPowerFromFollowingBuildingPanel() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Bonus: troop support
            Robot Center
            Level 30
            Power: 70000
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        assertTrue(phantom.niveau.isBlank())
        assertTrue(phantom.puissance.isBlank())
    }


    @Test
    fun robotCardDoesNotBorrowBonusOrSkillsFromFollowingBuildingPanel() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Robot Center
            Level 30
            Power: 70000
            ATK shooters +76%
            Pilot skill level 5
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        assertTrue(phantom.bonus.isBlank())
        assertTrue(phantom.competences.isBlank())
    }


    @Test
    fun robotCardDoesNotBorrowAnyStatsFromKnownLocalizedBuildingPanelTitles() {
        val buildingTitles = listOf(
            "Laboratory", "Laboratoire", "Kitchen", "Küche", "Cuisine",
            "Warehouse", "Entrepôt", "Barracks", "Caserne",
            "Medical Station", "Infirmary", "Command Center",
            "Gate", "Warden's Office", "Bureau du directeur",
            "Yard", "Cell", "Comms", "Robot Center", "Центр роботов", "Завод",
            "Склад", "Казармы", "Медпункт", "Командный центр", "Ворота",
            "Magazzino", "Caserma", "Infermeria", "Centro di comando", "Cancello", "Centro comunicazioni",
            "司令部", "지휘 센터", "通信センター", "통신 센터",
            "Warden's Office", "Director's Office", "Büro des Direktors", "Müdürün Ofisi",
            "Офис начальника", "典狱长办公室", "Ufficio del direttore", "实验室",
            "Двор", "Камера", "Центр связи", "Кухня", "Лаборатория",
            "厨房", "キッチン", "주방", "仓库", "倉庫", "창고",
            "兵营", "兵舎", "막사", "医疗站", "医療所", "의무실",
            "指挥中心", "大门", "門", "관문", "机器人中心",
            "ロボットセンター", "로봇 센터", "工厂", "工場", "공장",
            "院子", "中庭", "마당", "牢房", "独房", "감방",
            "通讯中心", "通信中心"
        )

        buildingTitles.forEach { buildingTitle ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                $buildingTitle
                Level 30
                Power: 70000
                ATK shooters +76%
                Pilot skill level 5
                """.trimIndent()
            )
            val phantom = result.robots.first { it.nom == "Phantom Cat" }

            assertTrue("Level leaked from building: $buildingTitle", phantom.niveau.isBlank())
            assertTrue("Power leaked from building: $buildingTitle", phantom.puissance.isBlank())
            assertTrue("Bonus leaked from building: $buildingTitle", phantom.bonus.isBlank())
            assertTrue("Skill leaked from building: $buildingTitle", phantom.competences.isBlank())
        }
    }


    @Test
    fun extractsRobotBonusesAndSeparatedSkillLevelsFromRealProfileLayouts() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Bastion
            Niv.10
            Power: 316800
            Pilote
            Niv.1
            Compétences du cœur
            Verrouillé
            ATQ des bombardiers +11 %
            DÉF des bombardiers +11 %
            Ranger
            Niv.25
            Power: 4063200
            Pilote
            Niv.2
            Compétences du cœur
            Niv.2
            ATQ des tireurs +19 %
            DÉF des tireurs +19 %
            Infercore
            Niv.90
            Power: 4666800
            Pilote
            Niv.9
            Compétences du cœur
            Niv.1
            ATQ des bombardiers +65 %
            ATQ des tireurs +65 %
            """.trimIndent()
        )

        val bastion = result.robots.first { it.nom == "Bastion" }
        val ranger = result.robots.first { it.nom == "Ranger" }
        val infercore = result.robots.first { it.nom == "Infercore" }

        assertEquals("10", bastion.niveau)
        assertEquals("316800", bastion.puissance)
        assertTrue(bastion.bonus.contains("ATQ des bombardiers +11 %"))
        assertTrue(bastion.bonus.contains("DÉF des bombardiers +11 %"))
        assertTrue(bastion.competences.contains("Pilote Niv.1"))
        assertTrue(bastion.competences.contains("Compétences du cœur verrouillées"))

        assertEquals("25", ranger.niveau)
        assertEquals("4063200", ranger.puissance)
        assertTrue(ranger.bonus.contains("ATQ des tireurs +19 %"))
        assertTrue(ranger.bonus.contains("DÉF des tireurs +19 %"))
        assertTrue(ranger.competences.contains("Pilote Niv.2"))
        assertTrue(ranger.competences.contains("Compétences du cœur Niv.2"))

        assertEquals("90", infercore.niveau)
        assertEquals("4666800", infercore.puissance)
        assertTrue(infercore.bonus.contains("ATQ des bombardiers +65 %"))
        assertTrue(infercore.bonus.contains("ATQ des tireurs +65 %"))
        assertTrue(infercore.competences.contains("Pilote Niv.9"))
        assertTrue(infercore.competences.contains("Compétences du cœur Niv.1"))
    }


    @Test
    fun robotPowerBadgeIgnoresGreenUpgradeValueBeforePilotLabel() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Bastion
            Niv.10
            316 800+11 520
            Pilote
            Niv.1
            Ranger
            Niv.25
            4 063 200+11 520
            Pilote
            Niv.2
            Infercore
            Niv.90
            4 666 800
            Pilote
            Niv.9
            """.trimIndent()
        )

        assertEquals("316 800", result.robots.first { it.nom == "Bastion" }.puissance)
        assertEquals("4 063 200", result.robots.first { it.nom == "Ranger" }.puissance)
        assertEquals("4 666 800", result.robots.first { it.nom == "Infercore" }.puissance)
    }



    @Test
    fun recognizesValiantAndScorpioAsSeparateRobotCards() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Valiant
            Level 12
            Scorpio
            Level 8
            """.trimIndent()
        )

        assertEquals(listOf("Valiant", "Scorpio"), result.robots.map { it.nom })
        assertEquals("12", result.robots.first { it.nom == "Valiant" }.niveau)
        assertEquals("8", result.robots.first { it.nom == "Scorpio" }.niveau)
    }


    @Test
    fun capturesAllFourTroopBonusCombinationsWithoutDroppingDefenseLines() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Infercore
            Niv.90
            Power: 4666800
            Pilote
            Niv.9
            Compétences du cœur
            Niv.1
            ATQ des bombardiers +65 %
            DÉF des bombardiers +65 %
            ATQ des tireurs +65 %
            DÉF des tireurs +65 %
            """.trimIndent()
        )

        val infercore = result.robots.first { it.nom == "Infercore" }
        assertTrue(infercore.bonus.contains("ATQ des bombardiers +65 %"))
        assertTrue(infercore.bonus.contains("DÉF des bombardiers +65 %"))
        assertTrue(infercore.bonus.contains("ATQ des tireurs +65 %"))
        assertTrue(infercore.bonus.contains("DÉF des tireurs +65 %"))
    }


    @Test
    fun recognizesRobotTroopBonusesAcrossAllSupportedGameLanguages() {
        val localizedBonuses = listOf(
            "ATQ des tireurs +12 %" to "DÉF des bombardiers +13 %",
            "ATTACK shooters +12 %" to "DEF bombers +13 %",
            "ANGRIFF Schützen +12 %" to "VERTEIDIGUNG Bombers +13 %",
            "SALDIRI nişancılar +12 %" to "SAVUNMA bombardıman uçakları +13 %",
            "АТАКА стрелки +12 %" to "ЗАЩИТА бомбардировщики +13 %",
            "攻击射手 +12 %" to "防御轰炸机 +13 %",
            "攻撃 射手 +12 %" to "防御 爆撃機 +13 %",
            "공격 사수 +12 %" to "방어 폭격기 +13 %",
            "ATTACCO tiratori +12 %" to "DIFESA bombardieri +13 %"
        )

        localizedBonuses.forEach { (attackLine, defenseLine) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Level 42
                $attackLine
                $defenseLine
                """.trimIndent()
            )
            val robot = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            assertTrue("Robot missing for: $attackLine", robot != null)
            assertTrue("Attack bonus missing: $attackLine; got: ${robot?.bonus}", robot?.bonus?.contains(attackLine) == true)
            assertTrue("Defense bonus missing: $defenseLine; got: ${robot?.bonus}", robot?.bonus?.contains(defenseLine) == true)
        }
    }


    @Test
    fun localizedRobotBonusesNeverLeakIntoTheNextRobotCard() {
        val localizedBonuses = listOf(
            "ATQ des tireurs +12 %" to "DÉF des bombardiers +13 %",
            "ATTACK shooters +12 %" to "DEF bombers +13 %",
            "ANGRIFF Schützen +12 %" to "VERTEIDIGUNG Bombers +13 %",
            "SALDIRI nişancılar +12 %" to "SAVUNMA bombardıman uçakları +13 %",
            "АТАКА стрелки +12 %" to "ЗАЩИТА бомбардировщики +13 %",
            "攻击射手 +12 %" to "防御轰炸机 +13 %",
            "攻撃 射手 +12 %" to "防御 爆撃機 +13 %",
            "공격 사수 +12 %" to "방어 폭격기 +13 %",
            "ATTACCO tiratori +12 %" to "DIFESA bombardieri +13 %"
        )

        localizedBonuses.forEach { (attackLine, defenseLine) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Level 42
                $attackLine
                $defenseLine
                Ranger
                Level 30
                """.trimIndent()
            )
            val phantom = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            val ranger = result.robots.firstOrNull { it.nom == "Ranger" }
            assertTrue("Phantom Cat missing for: $attackLine", phantom != null)
            assertTrue("Ranger missing for: $attackLine", ranger != null)
            assertTrue("Attack bonus missing: $attackLine", phantom?.bonus?.contains(attackLine) == true)
            assertTrue("Defense bonus missing: $defenseLine", phantom?.bonus?.contains(defenseLine) == true)
            assertTrue("Bonus leaked to Ranger: $attackLine / $defenseLine", ranger?.bonus.isNullOrBlank())
        }
    }



    @Test
    fun recognizesPilotAndCoreSkillLevelsAcrossAllSupportedGameLanguages() {
        val localizedSkills = listOf(
            "Pilote Niv.5" to "Compétences du cœur Niv.3",
            "Pilot Level 5" to "Core Skills Level 3",
            "Pilot Stufe 5" to "Kernfähigkeiten Stufe 3",
            "Pilot Seviye 5" to "Çekirdek Beceriler Seviye 3",
            "Пилот Уровень 5" to "Навыки ядра Уровень 3",
            "飞行员等级5" to "核心技能等级3",
            "パイロット レベル5" to "コアスキル レベル3",
            "조종사 레벨5" to "코어 스킬 레벨3",
            "Pilota Livello 5" to "Abilità del nucleo Livello 3"
        )

        localizedSkills.forEach { (pilotLine, coreLine) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                Level 42
                $pilotLine
                $coreLine
                Ranger
                Level 30
                """.trimIndent()
            )
            val phantom = result.robots.firstOrNull { it.nom == "Phantom Cat" }
            val ranger = result.robots.firstOrNull { it.nom == "Ranger" }
            assertTrue("Robot missing for: $pilotLine / $coreLine", phantom != null)
            assertTrue("Pilot level missing: $pilotLine; got: ${phantom?.competences}", phantom?.competences?.contains(pilotLine) == true)
            assertTrue("Core skill level missing: $coreLine; got: ${phantom?.competences}", phantom?.competences?.contains(coreLine) == true)
            assertTrue("Pilot skill leaked to Ranger: $pilotLine", ranger?.competences.isNullOrBlank())
        }
    }

    @Test
    fun recognizesLocalizedLockedCoreSkillLabels() {
        val lockedLabels = listOf(
            "Compétences du cœur Verrouillé",
            "Core Skills Locked",
            "Kernfähigkeiten Gesperrt",
            "Çekirdek Beceriler Kilitli",
            "Навыки ядра Заблокировано",
            "核心技能锁定",
            "コアスキル ロック中",
            "코어 스킬 잠김",
            "Abilità del nucleo Bloccata"
        )

        lockedLabels.forEach { label ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Bastion
                Level 10
                $label
                """.trimIndent()
            )
            val robot = result.robots.firstOrNull { it.nom == "Bastion" }
            assertTrue("Locked core skill not detected: $label; got: ${robot?.competences}", robot?.competences?.contains("Compétences du cœur verrouillées") == true)
        }
    }


    @Test
    fun readsRussianCyrillicRobotProfileFieldsWithoutBorrowingOtherCards() {
        val result = LandsOfJailOcrParser.parseLocalOcrText(
            """
            Phantom Cat
            Редкость: Легендарный
            Уровень: 42
            Мощь: 123456
            Бонус: АТАКА стрелки +76%
            Пилот ур. 5
            Навыки ядра ур. 3
            Ranger
            Уровень: 30
            Мощь: 80000
            """.trimIndent()
        )

        val phantom = result.robots.first { it.nom == "Phantom Cat" }
        val ranger = result.robots.first { it.nom == "Ranger" }

        assertEquals("Легендарный", phantom.rarete)
        assertEquals("42", phantom.niveau)
        assertEquals("123456", phantom.puissance)
        assertTrue(phantom.bonus.contains("АТАКА стрелки +76%"))
        assertTrue(phantom.competences.contains("Пилот ур. 5"))
        assertTrue(phantom.competences.contains("Навыки ядра ур. 3"))
        assertEquals("30", ranger.niveau)
        assertEquals("80000", ranger.puissance)
        assertTrue(ranger.bonus.isBlank())
        assertTrue(ranger.competences.isBlank())
    }


    @Test
    fun robotCardStopsAtBuildingTitlesSplitAcrossAdjacentOcrLines() {
        val splitBuildingTitles = listOf(
            "Robot" to "Center",
            "Command" to "Center",
            "Medical" to "Station",
            "Warden's" to "Office",
            "Director's" to "Office",
            "Büro des" to "Direktors",
            "Müdürün" to "Ofisi",
            "Ufficio del" to "direttore",
            "Forticlad" to "Lab",
            "Командный" to "центр",
            "Офис" to "начальника",
            "Центр" to "роботов",
            "机器人" to "中心",
            "司令" to "部",
            "ロボット" to "センター",
            "로봇" to "센터"
        )

        splitBuildingTitles.forEach { (firstTitleLine, secondTitleLine) ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                $firstTitleLine
                $secondTitleLine
                Level 30
                Power: 70000
                ATK shooters +76%
                Pilot skill level 5
                """.trimIndent()
            )
            val phantom = result.robots.first { it.nom == "Phantom Cat" }

            assertTrue("Level leaked from split building title: $firstTitleLine / $secondTitleLine", phantom.niveau.isBlank())
            assertTrue("Power leaked from split building title: $firstTitleLine / $secondTitleLine", phantom.puissance.isBlank())
            assertTrue("Bonus leaked from split building title: $firstTitleLine / $secondTitleLine", phantom.bonus.isBlank())
            assertTrue("Skill leaked from split building title: $firstTitleLine / $secondTitleLine", phantom.competences.isBlank())
        }
    }
    @Test
    fun robotCardStopsAtBuildingTitlesSplitAcrossThreeAdjacentOcrLines() {
        val splitBuildingTitles = listOf(
            listOf("Centre", "de", "commandement"),
            listOf("Centro", "di", "comando"),
            listOf("команд", "ный", "центр"),
            listOf("ロボ", "ット", "センター"),
            listOf("医", "疗", "站"),
            listOf("지휘", "센", "터")
        )

        splitBuildingTitles.forEach { titleLines ->
            val result = LandsOfJailOcrParser.parseLocalOcrText(
                """
                Phantom Cat
                ${titleLines[0]}
                ${titleLines[1]}
                ${titleLines[2]}
                Level 30
                Power: 70000
                ATK shooters +76%
                Pilot skill level 5
                """.trimIndent()
            )
            val phantom = result.robots.first { it.nom == "Phantom Cat" }

            assertTrue("Level leaked from three-line building title: $titleLines", phantom.niveau.isBlank())
            assertTrue("Power leaked from three-line building title: $titleLines", phantom.puissance.isBlank())
            assertTrue("Bonus leaked from three-line building title: $titleLines", phantom.bonus.isBlank())
            assertTrue("Skill leaked from three-line building title: $titleLines", phantom.competences.isBlank())
        }
    }

}

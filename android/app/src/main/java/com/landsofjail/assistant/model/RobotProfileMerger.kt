package com.landsofjail.assistant.model

import java.time.Instant
import java.util.UUID

/**
 * Fusionne les résultats OCR avec le profil local sans écraser les valeurs fiables.
 * Les champs incertains restent identifiés pour permettre leur confirmation ultérieure.
 */
fun mergeRobotProfileRecords(
    existing: List<RobotRecord>,
    incoming: List<RobotRecord>
): List<RobotRecord> {
    val merged = existing.toMutableList()
    val robotFields = setOf("niveau", "rarete", "bonus", "competences", "puissance")

    fun valueFor(robot: RobotRecord, field: String): String = when (field) {
        "niveau" -> robot.niveau
        "rarete" -> robot.rarete
        "bonus" -> robot.bonus
        "competences" -> robot.competences
        "puissance" -> robot.puissance
        else -> ""
    }

    incoming.forEach { raw ->
        val robotName = raw.nom.trim()
        if (robotName.isBlank()) return@forEach
        val identity = canonicalRobotIdentity(robotName)
        val existingIndex = merged.indexOfFirst {
            canonicalRobotIdentity(it.nom) == identity
        }
        val candidateFields = if (raw.incertain && raw.champsIncertains.isEmpty()) {
            robotFields
        } else {
            raw.champsIncertains.map { it.trim().lowercase() }.toSet()
        }
        val candidate = raw.copy(
            id = raw.id.ifBlank { UUID.randomUUID().toString() },
            champsIncertains = candidateFields.toList(),
            incertain = raw.incertain || candidateFields.isNotEmpty(),
            source = if (raw.source == "saisie_manuel") "capture_ia" else raw.source,
            updatedAtIso = raw.updatedAtIso.ifBlank { Instant.now().toString() }
        )

        if (existingIndex < 0) {
            merged.add(candidate)
            return@forEach
        }

        val previous = merged[existingIndex]
        val previousFields = if (previous.incertain && previous.champsIncertains.isEmpty()) {
            robotFields
        } else {
            previous.champsIncertains.map { it.trim().lowercase() }.toSet()
        }
        val keepManual = previous.source == "saisie_manuel"

        fun choose(field: String, oldValue: String, newValue: String): String = when {
            keepManual && field !in previousFields && oldValue.isNotBlank() -> oldValue
            field in candidateFields && oldValue.isNotBlank() -> oldValue
            newValue.isNotBlank() -> newValue
            else -> oldValue
        }

        val allUncertainFields = (previousFields + candidateFields).intersect(robotFields)
        val unresolvedFields = allUncertainFields.filter { field ->
            val oldReliable = valueFor(previous, field).isNotBlank() && field !in previousFields
            val newReliable = valueFor(candidate, field).isNotBlank() && field !in candidateFields
            !oldReliable && !newReliable
        }

        merged[existingIndex] = previous.copy(
            niveau = choose("niveau", previous.niveau, candidate.niveau),
            rarete = choose("rarete", previous.rarete, candidate.rarete),
            bonus = choose("bonus", previous.bonus, candidate.bonus),
            competences = choose("competences", previous.competences, candidate.competences),
            puissance = choose("puissance", previous.puissance, candidate.puissance),
            champsIncertains = unresolvedFields.toList(),
            incertain = unresolvedFields.isNotEmpty(),
            raisonIncertitude = if (unresolvedFields.isNotEmpty()) {
                candidate.raisonIncertitude ?: previous.raisonIncertitude
            } else null,
            source = if (keepManual) previous.source else candidate.source,
            portraitUri = previous.portraitUri.ifBlank { candidate.portraitUri },
            updatedAtIso = Instant.now().toString()
        )
    }

    return merged.sortedBy { it.nom.lowercase() }
}

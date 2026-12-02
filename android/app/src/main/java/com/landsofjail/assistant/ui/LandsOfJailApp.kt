                                robotPortraitUri = robot.portraitUri
                            }) {
                                Text(localizedUiText(language, "Modifier", "Edit", "Bearbeiten", "Düzenle", "Изменить", "编辑", "Modifica"))
                            }
                            TextButton(onClick = {
                                onSaveRobots(removeRobotRecordById(robots, robot.id))
                                if (editingRobotId == robot.id) {
                                    editingRobotId = null
                                    robotFormError = null
                                    robotName = ""; robotLevel = ""; robotRarity = ""
                                    robotPower = ""; robotBonus = ""; robotSkills = ""
                                    robotPortraitUri = null
                                }
                            }) {
                                Text(resourceUiText(language, "remove"))
                            }
                        }
                        val meta = listOf(robot.rarete, robot.puissance.takeIf { it.isNotBlank() }?.let { "Puissance $it" }).filterNotNull()
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        if (robot.bonus.isNotBlank()) Text("Bonus : ${robot.bonus}", style = MaterialTheme.typography.bodySmall)
                        if (robot.competences.isNotBlank()) Text("Compétences : ${robot.competences}", style = MaterialTheme.typography.bodySmall)
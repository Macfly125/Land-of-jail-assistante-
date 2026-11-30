# Évaluation d'un moteur OCR cyrillique pour Android

Date : 2026-11-27  
Branche : `audit/ameliorations-android`

## Constat vérifié dans le code

`LandsOfJailOcrParser` exécute actuellement les recognizers ML Kit Latin, chinois, japonais et coréen. Il n'existe pas de recognizer cyrillique dans la chaîne actuelle. Les dictionnaires russes du classificateur de catégories peuvent reconnaître du texte russe **déjà extrait**, mais ne prouvent pas que les pixels d'une capture russe sont lus.

Le module Android cible API 35, minSdk 26 et construit un APK universel avec les splits ABI désactivés. L'ajout d'une bibliothèque OCR native doit donc être évalué sur la taille du paquet, les ABI embarquées, le temps de chargement et la mémoire ; aucun coût binaire précis ne doit être annoncé avant un build comparatif.

## Option étudiée : Tesseract4Android

Références officielles consultées :

- [Tesseract4Android README](https://github.com/adaptech-cz/Tesseract4Android)
- [Tesseract4Android releases](https://github.com/adaptech-cz/Tesseract4Android/releases)
- [rus.traineddata — tessdata](https://github.com/tesseract-ocr/tessdata/blob/main/rus.traineddata)
- [rus.traineddata — tessdata_best](https://github.com/tesseract-ocr/tessdata_best/blob/main/rus.traineddata)
- [Documentation des modèles Tesseract](https://tesseract-ocr.github.io/tessdoc/Data-Files.html)

Éléments confirmés :

- Tesseract4Android 4.9.0 utilise Tesseract OCR 5.5.1 et Leptonica 1.85.0.
- Android 5.0 / API 21 minimum ; compatible avec le minSdk 26 de l'application.
- Deux variantes sont publiées : Standard mono-thread et OpenMP multi-thread.
- Les fichiers de modèles v4 doivent être placés dans un dossier `tessdata` lisible par l'application.
- Pour Android 10/API 29 et plus, le stockage privé de l'application est le chemin adapté.
- La documentation indique qu'un modèle peut être téléchargé plutôt que livré dans l'APK, afin d'éviter de dupliquer les données linguistiques.
- La page GitHub du modèle russe `rus.traineddata` indique environ 19 Mo dans le dépôt `tessdata` et environ 14,6 Mo dans `tessdata_best`. Ces tailles ne sont pas une mesure de la variante `tessdata_fast` et doivent être revérifiées sur l'asset exact avant intégration.
- Les modèles `tessdata_fast` privilégient la vitesse ; `tessdata_best` privilégie la précision au prix d'une reconnaissance plus lente. Les modèles fast/best utilisent le moteur LSTM (OEM 1).

## Décision actuelle

**Ne pas ajouter Tesseract4Android à l'APK dans ce commit.** La bibliothèque contient du code natif et le projet distribue un APK universel. Le gain réel en reconnaissance russe n'a pas encore été mesuré sur des captures Lands of Jail, et le coût de taille/performances n'a pas été mesuré sur un appareil.

Le choix d'architecture à tester en prototype est :

1. Conserver ML Kit comme chemin principal pour les scripts actuellement couverts.
2. Déclencher le chemin russe uniquement si l'écran ou le texte contient des indices cyrilliques plausibles, ou si ML Kit n'a pas fourni de texte utile.
3. Pour respecter le fonctionnement hors ligne dès l'installation, privilégier un modèle russe versionné embarqué dans les assets de l'APK, puis copié une seule fois dans le stockage privé de l'application. Le téléchargement à la demande reste une solution de repli facultative, jamais une condition obligatoire.
4. Écrire dans un fichier temporaire privé, vérifier la taille attendue et le SHA-256 publié/configuré, puis renommer atomiquement vers `filesDir/tesseract/tessdata/rus.traineddata`.
5. Gérer téléchargement interrompu, reprise ou redémarrage propre, espace disque insuffisant, réseau absent, modèle corrompu et suppression/remplacement de version.
6. Si le modèle embarqué est absent, invalide ou incomplet, retourner un statut explicite et conserver le fonctionnement ML Kit existant ; ne pas exiger de connexion réseau et ne pas convertir une classification lexicale en preuve OCR.
7. Utiliser une instance Tesseract isolée, appeler `recycle()` dans tous les chemins de sortie et exécuter la reconnaissance hors du thread UI.
8. Limiter les zones de lecture et les caractères autorisés lorsque le type de panneau est connu, sans imposer une whitelist qui supprimerait les valeurs ou libellés inconnus.

## Conditions obligatoires avant intégration

- Un petit corpus d'images de jeu réellement en cyrillique, avec provenance, résolution et annotation humaine.
- Comparaison de `tessdata_fast` et `tessdata_best` sur les mêmes images : taux exact par ligne, nombres exacts, temps de traitement et mémoire.
- Tests instrumentés sur émulateur et au moins un appareil Android réel avant de déclarer la fonctionnalité opérationnelle.
- Mesure de l'augmentation exacte de l'APK universel et de l'espace disque occupé par le modèle téléchargé.
- Vérification du SHA-256, du type MIME, de la taille et de l'URL de téléchargement ; aucune donnée modèle exécutée ou décompressée depuis un emplacement public partagé.
- Test de non-régression : aucune valeur incertaine ne doit être enregistrée comme progression confirmée.

## Limite à ne pas masquer

Les tests de dictionnaire russe du classificateur sont des tests de texte déjà disponible. Ils ne constituent pas des tests de reconnaissance de pixels. Tant que le prototype et le corpus cyrillique ne passent pas les conditions ci-dessus, l'application doit annoncer cette limite plutôt que prétendre prendre en charge les captures russes.

## État

- Évaluation documentaire : effectuée.
- Dépendance native intégrée : non.
- Modèle russe intégré ou téléchargé par l'application : non.
- Première capture authentique russe reçue et annotée manuellement le 30 novembre 2026 ; image conservée hors du dépôt public pour ne pas publier les éléments de profil/chat.
- Essai exploratoire Tesseract 5.5.0 sur recadrages : badge de puissance et bouton « МАГАЗИН » lisibles ; compteurs de ressources partiellement reconnus. Ce n'est pas encore un test Android ni Tesseract4Android.
- Validation OCR russe dans l'application Android : non effectuée.

## Vérification complémentaire de ML Kit (27 novembre 2026)

Documentation Google consultée :

- [Scripts reconnus par Text Recognition v2](https://developers.google.com/ml-kit/vision/text-recognition/v2) : les scripts annoncés sont Latin, chinois, devanagari, japonais et coréen. Le cyrillique russe n'est pas dans la liste.
- [Langues prises en charge](https://developers.google.com/ml-kit/vision/text-recognition/v2/languages) : la liste des langues évaluées comprend notamment le serbe latin (`sr-Latn`), mais ne propose pas de russe cyrillique comme langue reconnue par Text Recognition v2.
- [Identification de langue](https://developers.google.com/ml-kit/language/identification/android) : l'API Language Identification identifie une langue à partir d'une chaîne déjà reconnue ; elle n'extrait pas les caractères russes depuis les pixels. Elle ne remplace donc pas un moteur OCR cyrillique.
- [Installation Android de Text Recognition v2](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) : les modèles peuvent être liés à l'APK (plus volumineux, disponibles immédiatement) ou téléchargés par Google Play Services (APK plus léger, premier usage potentiellement retardé). Cette flexibilité ne crée pas une prise en charge du cyrillique absent de la liste des scripts.

**Conclusion confirmée :** ajouter un recognizer ML Kit supplémentaire parmi les scripts officiels actuellement documentés ne résout pas la lecture du russe cyrillique. Le prototype Tesseract reste la piste séparée à mesurer ; aucune dépendance ni modèle n'est ajouté avant comparaison sur captures authentiques.


## Précision produit : priorité au fonctionnement hors ligne (30 novembre 2026)

La stratégie « téléchargement obligatoire à la première utilisation » décrite dans la première version de cette évaluation ne correspond pas à la contrainte produit du projet : l'application doit rester utilisable sans compte payant, sans clé IA et sans connexion obligatoire.

La préférence à mesurer est donc :

- embarquer le fichier rus.traineddata dans les ressources de l'application ;
- copier ce fichier une seule fois vers le dossier privé de l'application (filesDir/tesseract/tessdata/) avant l'initialisation de Tesseract ;
- ne jamais télécharger le modèle à l'ouverture de l'application ;
- ne lancer le moteur russe qu'en fallback ciblé, hors du thread UI, et non à chaque capture périodique ;
- garder ML Kit comme chemin principal pour les langues et scripts qu'il reconnaît déjà.

Le modèle candidat est la variante russe tessdata_fast (fichier rus.traineddata). La taille exacte de l'asset et l'augmentation réelle de l'APK universel devront être mesurées pendant le build ; aucune taille finale n'est promise à ce stade. Le SHA-256 du fichier exact devra être épinglé avant toute intégration.

**Décision mise à jour :** modèle embarqué préféré pour garantir le hors-ligne ; dépendance Tesseract toujours non intégrée tant que la capture russe authentique et le test comparatif ne sont pas disponibles. Cette modification est une clarification d'architecture, pas une déclaration de prise en charge OCR russe.

## Résultat de la première capture réelle (30 novembre 2026)

La première capture d'accueil en russe a maintenant été reçue. Elle confirme que l'écran contient un mélange de chiffres, d'icônes et de texte cyrillique. Le badge de puissance est clairement distinct de la rangée de ressources : `274 403 642` apparaît dans le badge bleu à l'icône de poing. La boutique affiche le libellé `МАГАЗИН`.

Un essai local exploratoire de Tesseract 5.5.0 sur plusieurs recadrages agrandis a correctement extrait la puissance et le mot de la boutique. En revanche, la lecture des compteurs de ressources reste incomplète/variable (`166.2M` partiellement lu, `185.5M` partiellement lu, `5.7M` mal lu, tandis que `819.7K` est mieux conservé). La valeur `2.2B` n'a pas été correctement extraite dans ce réglage.

Cette mesure n'est pas une validation du futur moteur Android : le binaire et les modèles installés dans l'environnement d'analyse ne sont pas la dépendance Tesseract4Android ni le modèle `tessdata_fast/rus.traineddata` qui pourraient être embarqués dans l'APK. Elle montre néanmoins qu'un OCR cyrillique générique ne suffit pas à garantir la lecture fiable de petits compteurs stylisés.

Conséquence pour le prototype : traiter séparément les zones de chiffres (prétraitement, reconnaissance numérique et validation de format), préserver la géométrie des boîtes, et utiliser les icônes/positions pour typer les compteurs uniquement si la correspondance est validée. Ne jamais convertir automatiquement un nombre de la rangée en type de ressource sur la seule base de son ordre dans le texte OCR.
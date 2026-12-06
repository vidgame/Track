# 1RM estimé : définition commune

Le 1RM estimé compare des séries de charges et de répétitions différentes. Le score de progression Android et le laboratoire PC (`track-desktop`) utilisent la même définition :

- **Formule d'Epley** : `charge × (1 + répétitions / 30)`. Une série d'une seule répétition vaut sa charge.
- **1 à 12 répétitions seulement.** Au-delà, l'estimation devient trop imprécise : la série n'a pas de 1RM estimé.
- **Exercices au poids du corps** : charge = poids du corps enregistré dans la série + lest (ou − assistance), minimum 0. Une série sans poids du corps enregistré n'a pas de 1RM estimé : le poids actuel du profil n'est jamais utilisé à la place.

Implémentations : `estimatedOneRepMax` (`app/src/main/java/com/example/gymtracker/ProgressionScore.kt`) et `e1rm` (`track-desktop/src/analysis.mjs`). Les deux sont testées sur les mêmes cas : [`e1rm-cases.json`](e1rm-cases.json).

## Records de l'application

Les écrans Records, médailles et objectifs d'Android affichent la **performance** de la meilleure série (`calculatePerformance`). Elle applique Epley sans limite de répétitions, pour qu'un exercice fait uniquement en séries longues ait quand même un record. Ce n'est pas le 1RM estimé ci-dessus : un record Android peut donc venir d'une série que l'analyse PC ignore.

Pour éviter la confusion, l'application appelle cette valeur **« Performance »** partout (records, historique, graphique, Rewind) et réserve « 1RM estimé » au score de progression. Le bouton ⓘ de l'écran Records explique les deux calculs et le cas des exercices au poids du corps (`EstimationMethods.kt`).

package com.example.gymtracker

import java.io.File

internal val PROFILE_PICTURE_NAME = Regex("""profile_picture_[A-Za-z0-9_-]+[.]jpg""")
internal const val CACHE_EXPORT_MAX_AGE_MS = 24L * 60 * 60 * 1000

/**
 * - photos de profil qu'aucun compte (actif ou archivé) ne référence plus ;
 * - exports d'analyse et APK de mise à jour de plus de 24 h (le partage ou
 *   l'installation sont terminés depuis longtemps).
 */
internal fun cleanupLocalCaches(filesDir: File, cacheDir: File, referencedPictures: Set<String>, now: Long) {
    // A picture being saved right now is not referenced yet: only remove older files.
    filesDir.listFiles()?.filter {
        it.isFile && PROFILE_PICTURE_NAME.matches(it.name) && it.name !in referencedPictures &&
            now - it.lastModified() > 60L * 60 * 1000
    }
        ?.forEach { it.delete() }
    for (name in listOf("analysis-exports", "updates")) {
        // Un export d'analyse occupe son propre dossier, pour garder un nom de fichier lisible.
        File(cacheDir, name).listFiles()?.filter { now - it.lastModified() > CACHE_EXPORT_MAX_AGE_MS }
            ?.forEach { it.deleteRecursively() }
    }
}

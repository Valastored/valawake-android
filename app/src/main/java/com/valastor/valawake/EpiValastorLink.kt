package com.valastor.valawake

import android.content.Context
import android.net.Uri

/** Lecture des emplois du temps d'EpiValastor (même téléphone). */
object EpiValastorLink {
    // Nouveau nom de paquet d'EpiValastor (2.9+), puis l'ancien en secours
    private val PACKAGES = listOf("com.valastor.epivalastor", "com.example.epivalastor")

    private fun installed(context: Context, pkg: String) = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: Exception) { false }

    /** Paquet EpiValastor présent sur le téléphone (le nouveau en priorité). */
    private fun pkg(context: Context): String? = PACKAGES.firstOrNull { installed(context, it) }

    private fun uri(context: Context, path: String): Uri? = pkg(context)?.let { Uri.parse("content://$it.links/$path") }

    fun isInstalled(context: Context): Boolean = pkg(context) != null

    /** (nom, lien ICS) des agendas activés dans EpiValastor, ou null si l'app est absente / trop ancienne. */
    fun read(context: Context): List<Pair<String, String>>? = try {
        uri(context, "links")?.let { u -> context.contentResolver.query(u, null, null, null, null) }?.use { c ->
            val iName = c.getColumnIndexOrThrow("name")
            val iUrl = c.getColumnIndexOrThrow("url")
            val iEnabled = c.getColumnIndexOrThrow("enabled")
            buildList {
                while (c.moveToNext()) {
                    if (c.getInt(iEnabled) == 1) add(c.getString(iName) to c.getString(iUrl))
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Matières masquées dans EpiValastor, ou null si indisponible. */
    fun readHidden(context: Context): Set<String>? = try {
        uri(context, "hidden")?.let { u -> context.contentResolver.query(u, null, null, null, null) }?.use { c ->
            val i = c.getColumnIndexOrThrow("title")
            buildSet { while (c.moveToNext()) add(c.getString(i)) }
        }
    } catch (e: Exception) {
        null
    }
}

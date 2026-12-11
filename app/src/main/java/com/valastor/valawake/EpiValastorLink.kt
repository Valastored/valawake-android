package com.valastor.valawake

import android.content.Context
import android.net.Uri

/** Lecture des emplois du temps d'EpiValastor (même téléphone). */
object EpiValastorLink {
    private val URI: Uri = Uri.parse("content://com.example.epivalastor.links/links")
    private val HIDDEN_URI: Uri = Uri.parse("content://com.example.epivalastor.links/hidden")
    const val PACKAGE = "com.example.epivalastor"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    } catch (e: Exception) { false }

    /** (nom, lien ICS) des agendas activés dans EpiValastor, ou null si l'app est absente / trop ancienne. */
    fun read(context: Context): List<Pair<String, String>>? = try {
        context.contentResolver.query(URI, null, null, null, null)?.use { c ->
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
        context.contentResolver.query(HIDDEN_URI, null, null, null, null)?.use { c ->
            val i = c.getColumnIndexOrThrow("title")
            buildSet { while (c.moveToNext()) add(c.getString(i)) }
        }
    } catch (e: Exception) {
        null
    }
}

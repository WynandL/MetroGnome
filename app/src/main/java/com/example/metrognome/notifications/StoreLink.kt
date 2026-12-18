package com.example.metrognome.notifications

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI
import java.net.URISyntaxException

/**
 * A notification's optional `storeUrl` data key: tapping the notification opens that Play Store
 * app page (e.g. to announce one of the dev's other apps) instead of only opening MetroGnome.
 *
 * Only a Play Store app page is accepted, never an arbitrary web address, so a stray or
 * mistyped payload cannot send users anywhere else:
 *   https://play.google.com/store/apps/details?id=<package>[&referrer=...]
 *   market://details?id=<package>[&...]
 * Anything else is ignored and the tap just opens the app (and `openTab`, if given).
 *
 * The rest of the query (a `referrer=utm_source%3Dmetrognome...` for install attribution in
 * the other app's Play Console) is carried through untouched.
 *
 * Both notification paths end in [com.example.metrognome.MainActivity]: when the app is
 * backgrounded the system posts a notification payload itself and copies the data keys onto
 * the launch intent, so the Activity, not [MetroFcmService], is where the link is opened.
 * Parsing is pure `java.net.URI` so it runs in JVM tests (`StoreLinkTest`).
 */
object StoreLink {

    /** FCM data key, and the launch intent extra it is copied onto. */
    const val EXTRA_STORE_URL = "storeUrl"

    private val PACKAGE_ID = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""")

    /**
     * The `market://details?...` form of [raw] if it is a Play Store app page, else null.
     * The market form opens the Play Store app directly (no browser hop, no chooser).
     */
    fun marketUriOf(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val uri = try {
            URI(raw.trim())
        } catch (_: URISyntaxException) {
            return null
        }
        val isWebPage = uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("play.google.com", ignoreCase = true) &&
            uri.path == "/store/apps/details"
        val isMarket = uri.scheme.equals("market", ignoreCase = true) &&
            uri.host.equals("details", ignoreCase = true) &&
            uri.path.isNullOrEmpty()
        if (!isWebPage && !isMarket) return null
        if (uri.userInfo != null || uri.port != -1) return null

        val query = uri.rawQuery ?: return null
        val id = query.split('&')
            .firstOrNull { it.startsWith("id=") }
            ?.removePrefix("id=")
            ?: return null
        if (!PACKAGE_ID.matches(id)) return null
        return "market://details?$query"
    }

    /** The https form of a market URI from [marketUriOf], for phones without the Play Store. */
    fun webUriOf(marketUri: String): String =
        "https://play.google.com/store/apps/" + marketUri.removePrefix("market://")

    /**
     * Opens [raw] in the Play Store if it is a valid store link. Returns whether it opened.
     * Falls back to the browser when the Play Store app is missing (e.g. de-Googled phones).
     */
    fun open(context: Context, raw: String?): Boolean {
        val market = marketUriOf(raw) ?: return false
        val store = Intent(Intent.ACTION_VIEW, Uri.parse(market))
            .setPackage("com.android.vending")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(webUriOf(market)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for (intent in listOf(store, web)) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // try the next form
            }
        }
        return false
    }
}

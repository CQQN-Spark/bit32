package dev.armbat

import android.content.Context

/**
 * Per-game preferences that belong to the player rather than to the guest:
 * favourites and a tiny play history.
 *
 * They live in the container's own preferences, so deleting an archive (which
 * deliberately leaves its save data alone) also leaves a record of when it was
 * last played until the user clears the app's data.
 */
object GamePrefs {

    private const val PREFS = "bit32.games"

    private const val FAVORITES = "favorites"
    private const val PLAY_COUNT_PREFIX = "plays."
    private const val LAST_PLAYED_PREFIX = "last."

    fun favorites(context: Context): Set<String> =
        preferences(context).getStringSet(FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun isFavorite(context: Context, packageName: String): Boolean =
        favorites(context).contains(packageName)

    fun setFavorite(context: Context, packageName: String, favorite: Boolean) {
        val current = favorites(context).toMutableSet()
        if (favorite) current.add(packageName) else current.remove(packageName)
        preferences(context).edit().putStringSet(FAVORITES, current).apply()
    }

    /** Records the moment a game was started and increments its launch count. */
    fun recordLaunch(context: Context, packageName: String, at: Long = System.currentTimeMillis()) {
        val prefs = preferences(context)
        val count = prefs.getInt(PLAY_COUNT_PREFIX + packageName, 0) + 1
        prefs.edit()
            .putInt(PLAY_COUNT_PREFIX + packageName, count)
            .putLong(LAST_PLAYED_PREFIX + packageName, at)
            .apply()
    }

    fun launchCount(context: Context, packageName: String): Int =
        preferences(context).getInt(PLAY_COUNT_PREFIX + packageName, 0)

    fun lastPlayed(context: Context, packageName: String): Long =
        preferences(context).getLong(LAST_PLAYED_PREFIX + packageName, 0L)

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

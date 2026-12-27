package dk.lifelist.app

import android.content.Context

/**
 * The one setting that changes what the app is willing to claim, remembered between launches.
 *
 * It was not remembered before: the target lived in a `remember` block, so every cold start put
 * it back to the default and a person who had decided they wanted 95% got 90% the next morning
 * without being told. A preference the user cannot make stick is not a preference.
 *
 * Stored as the *target accuracy*, not as the threshold it resolves to. The threshold depends on
 * the group and on the model, and both change under a phone that has been sitting in a pocket;
 * the accuracy the person asked for does not. Spec §4.4 already makes the rollup a display-time
 * decision for exactly this reason.
 */
object Prefs {

    private const val FILE = "lifelist.settings"
    private const val TARGET = "target_accuracy"
    private const val ASKED_WHERE = "asked_where"
    private const val ASKED_UPDATE = "asked_for_update_at"
    private const val BACKED_UP = "backed_up_at"

    /** What the person last asked for. 0.95 until they say otherwise. */
    const val DEFAULT_TARGET = 0.95f

    fun target(context: Context): Float =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getFloat(TARGET, DEFAULT_TARGET)

    fun setTarget(context: Context, target: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putFloat(TARGET, target)
            .apply()
    }

    /** Whether the question about location has been put once. It is not put twice. */
    fun askedWhere(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ASKED_WHERE, false)

    fun setAskedWhere(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ASKED_WHERE, true).apply()
    }

    /** When GitHub was last asked for a newer version. */
    fun askedForUpdate(context: Context): Long =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong(ASKED_UPDATE, 0L)

    fun setAskedForUpdate(context: Context, at: Long) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong(ASKED_UPDATE, at).apply()
    }

    /** When the list was last taken off the phone, or null if it never has been. */
    fun backedUp(context: Context): Long? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getLong(BACKED_UP, 0L).takeIf { it > 0 }

    fun setBackedUp(context: Context, at: Long) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putLong(BACKED_UP, at)
            .apply()
    }
}

package dk.lifelist.app

/** Why somebody is looking for a name, which decides what picking one does. */
sealed interface Why {
    /** To read about it. */
    data object Read : Why

    /** To put it on the list. */
    data object Add : Why

    /** To name the photograph on screen. */
    data object Photo : Why

    /** To name what was just recorded. */
    data class Heard(val clip: String) : Why

    /** To change a sighting, on the list or not added yet. */
    data class Rename(val id: String) : Why
}

/** A sighting looking for its name: what for, what to note on it, and what to fall back on. */
data class Pick(
    val why: Why,
    /** What they typed, which stays on the sighting whatever it is called. */
    val note: String? = null,
    /** The safe answer, such as "Crows, magpies and jays". */
    val broad: Int,
)

/**
 * Everywhere there is to be.
 *
 * A stack of these is the whole of getting about, so Back always means "what I was looking at
 * a moment ago", at the same place in the same list. There were six screens and nine sheets,
 * and each sheet had its own idea of what Back did.
 */
sealed interface Place {
    data object Home : Place
    data class Branch(val group: String, val section: String? = null) : Place
    data class Family(val taxonId: Int, val filter: String = "") : Place
    /** [pick] when it was opened to decide whether this is what somebody saw. */
    data class Species(val taxonId: Int, val pick: Pick? = null) : Place
    data class Find(val why: Why) : Place

    /** Shape, size and time of year, for somebody with no name to type. */
    data class Lookalikes(val why: Why, val note: String = "", val group: String? = null) : Place
    data object Mine : Place

    /** Every sighting, where it was. */
    data object Atlas : Place

    /** Saying where one sighting was. */
    data class Spot(val id: String) : Place
    data object Drafts : Place

    /** Also a sighting that is not on the list yet. */
    data class Sighting(val id: String) : Place

    /** [id] when the photograph belongs to a sighting that already exists. */
    data class Capture(val id: String? = null) : Place
    data object Thinking : Place
    data object Result : Place

    /** Your photograph over the book's. [id] null for the one on the result screen. */
    data class Compare(val id: String?, val taxonId: Int) : Place

    /** [id] when the sound belongs to a sighting that already exists. */
    data class Listen(val id: String? = null) : Place

    /** Light icons in the status bar: the top of these pages is dark or coloured. */
    val darkTop: Boolean get() = this is Branch || this is Family || this is Capture || this is Thinking
}

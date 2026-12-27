package com.buildledger.core.model

/**
 * Who usually works on what: the kinds of worker that are proposed for a work, the one most needed first. Nothing else depends on it. Whoever isn't here is typed, and
 * is then in the list too ([WorkerKind.typed]).
 */
object Trades {
    /** How a word in the name of a category or a work begins, and who does it. */
    private val WORK = listOf(
        "excavat digging earth" to "Machine operator, Driver",
        "foundation rcc concrete slab column beam" to "Mistri, Bar bender, Shuttering mistri, Mixer operator, Concrete labour",
        "steel shutter rebar" to "Bar bender, Shuttering mistri, Shuttering helper",
        "brick block masonry" to "Mistri",
        "plaster" to "Plaster mistri, Mistri",
        "waterproof" to "Waterproofing mistri",
        "tile flooring marble granite stone" to "Tile mistri, Tile helper, Marble mistri, Granite mistri",
        "plumb pipe sanitary tank septic bore" to "Plumber, Plumber helper, Pipe fitter",
        "electric light wiring solar camera" to "Electrician, Electrician helper, Wireman, AC mechanic",
        "paint putty primer" to "Painter, Putty mistri, Painter helper",
        "polish" to "Polish mistri",
        "ceiling pop" to "False ceiling mistri, POP mistri",
        "carpent door window kitchen wood furniture wardrobe" to "Carpenter, Carpenter helper, Polish mistri",
        "fabricat weld grill gate railing" to "Welder, Fabricator, Welder helper",
        "glass alumin" to "Glass fitter, Aluminium fitter",
        "transport lorry truck" to "Driver, Loader",
        "equipment rental machine crane" to "Machine operator, Driver",
    ).map { (words, who) -> words.split(' ') to who.split(", ").map { WorkerKind.typed(it, null) } }

    /** Needed on every site. */
    private val EVERYWHERE = listOf("Labour", "Helper").map { WorkerKind.typed(it, null) }

    /** For a work, by the name of its [category]; if that says nothing, such as "Labour & Mistri", by its own [name]. With nothing known about it a mistri, labour and helpers. */
    fun of(category: String, name: String = ""): List<WorkerKind> {
        fun who(text: String) = text.lowercase().split(Regex("[^\\p{L}]+")).let { said -> WORK.filter { (words, _) -> words.any { w -> said.any { it.startsWith(w) } } }.flatMap { it.second } }
        return (who(category).ifEmpty { who(name) }.ifEmpty { listOf(WorkerKind.of(WorkerRole.MISTRI, "")) } + EVERYWHERE).distinct()
    }

    /** Everybody there is a name for: first the usual ones, then by the course of the work. */
    val ALL: List<WorkerKind> = (listOf("Mistri", "Labour", "Helper", "Supervisor").map { WorkerKind.typed(it, null) } + WORK.flatMap { it.second } + listOf("Engineer", "Storekeeper", "Watchman", "Cleaner", "Gardener").map { WorkerKind.typed(it, null) }).distinct()
}

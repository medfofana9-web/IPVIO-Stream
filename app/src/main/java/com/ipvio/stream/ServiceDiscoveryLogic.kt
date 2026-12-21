package com.ipvio.stream

/** Metadata-only collection queries. Every discover request is restricted to the selected US subscription catalog. */
object ServiceDiscoveryLogic {
    data class Shelf(val id: String, val title: String)
    private val services = setOf(8, 9, 350, 337, 1899, 15, 531, 386, 43)
    val core = listOf(Shelf("popular", "Top 10 by popularity"), Shelf("trending", "Trending this week"),
        Shelf("new", "Recent releases"), Shelf("rated", "Highly rated"))
    fun genres(tv: Boolean): List<Shelf> = (if (tv)
        listOf(10759 to "Action & adventure", 35 to "Comedy", 18 to "Drama", 80 to "Crime", 9648 to "Mystery",
            10765 to "Sci-fi & fantasy", 16 to "Animation", 99 to "Documentary", 10751 to "Family", 10764 to "Reality")
    else listOf(28 to "Action", 35 to "Comedy", 18 to "Drama", 53 to "Thriller", 10749 to "Romance",
        878 to "Science fiction", 16 to "Animation", 99 to "Documentary", 10751 to "Family", 27 to "Horror",
        80 to "Crime", 12 to "Adventure", 14 to "Fantasy", 9648 to "Mystery")).map { Shelf("genre-${it.first}", it.second) }

    fun path(service: Int, tv: Boolean, shelf: String, today: String, page: Int = 1): String? {
        if (service !in services || page !in 1..20 || !Regex("""\d{4}-\d{2}-\d{2}""").matches(today)) return null
        if (shelf == "trending" || (core + genres(tv)).none { it.id == shelf }) return null
        val type = if (tv) "tv" else "movie"
        val date = if (tv) "first_air_date" else "primary_release_date"
        val sort = when (shelf) { "new" -> "$date.desc"; "rated" -> "vote_average.desc"; else -> "popularity.desc" }
        val filter = when {
            shelf == "new" -> "&$date.lte=$today&vote_count.gte=15"
            shelf == "rated" -> "&vote_count.gte=100"
            shelf.startsWith("genre-") -> "&with_genres=${shelf.removePrefix("genre-")}"
            else -> ""
        }
        return "discover/$type?watch_region=US&with_watch_providers=$service&with_watch_monetization_types=flatrate&include_adult=false&sort_by=$sort&page=$page$filter"
    }
}

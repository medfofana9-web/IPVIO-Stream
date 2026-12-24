package com.ipvio.stream

/**
 * Rows of a streaming service's page (Netflix, Prime Video, Disney+ …), Netflix-style (Med, 24 Dec 2026): trending, the
 * service's Top 10 movies and series, new, popular, acclaimed and genre rows. Every row is one or two TMDB "discover" queries
 * limited to the service's US subscription catalog (JustWatch data). Pure logic, tested in ServiceHubLogicTest.
 */
object ServiceHubLogic {
    enum class Kinds { MOVIE, TV, BOTH }

    /** [key] names the row in the cache; [movie]/[tv] are the extra discover parameters per kind; [top] = ranked Top 10. */
    data class Shelf(val key: String, val title: String, val kinds: Kinds, val movie: String, val tv: String, val top: Boolean = false)

    /** Genre rows: title, movie genre id, series genre id (TMDB uses different ids for some series genres). */
    private val GENRES = listOf(
        Triple("Action & Adventure", 28, 10759), Triple("Comedies", 35, 35), Triple("Dramas", 18, 18), Triple("Crime", 80, 80),
        Triple("Sci-Fi & Fantasy", 878, 10765), Triple("Thrillers & Mysteries", 53, 9648), Triple("Documentaries", 99, 99),
        Triple("Animation", 16, 16), Triple("Kids & Family", 10751, 10762)
    )

    /** The page's rows in order. [today] and [yearAgo] are ISO dates (yyyy-MM-dd). */
    fun shelves(service: String, today: String, yearAgo: String): List<Shelf> = listOf(
        Shelf("trending", "Trending Now", Kinds.BOTH,
            "sort_by=popularity.desc&primary_release_date.gte=$yearAgo&primary_release_date.lte=$today",
            "sort_by=popularity.desc&first_air_date.gte=$yearAgo&first_air_date.lte=$today"),
        Shelf("top_movies", "Top 10 Movies on $service Today", Kinds.MOVIE, "sort_by=popularity.desc", "", top = true),
        Shelf("top_tv", "Top 10 Series on $service Today", Kinds.TV, "", "sort_by=popularity.desc", top = true),
        Shelf("new", "New on $service", Kinds.BOTH,
            "sort_by=primary_release_date.desc&primary_release_date.lte=$today&vote_count.gte=10",
            "sort_by=first_air_date.desc&first_air_date.lte=$today&vote_count.gte=10"),
        Shelf("popular_movies", "Popular Movies", Kinds.MOVIE, "sort_by=popularity.desc&page=2", ""),
        Shelf("popular_tv", "Popular Series", Kinds.TV, "", "sort_by=popularity.desc&page=2"),
        Shelf("acclaimed", "Critically Acclaimed", Kinds.BOTH,
            "sort_by=vote_average.desc&vote_count.gte=1000", "sort_by=vote_average.desc&vote_count.gte=500")
    ) + GENRES.map { (t, m, s) ->
        Shelf("g$m", t, Kinds.BOTH, "sort_by=popularity.desc&with_genres=$m", "sort_by=popularity.desc&with_genres=$s")
    }

    /** Discover path for one kind of a shelf, limited to the service's US subscription titles. */
    fun path(serviceId: Int, tv: Boolean, shelf: Shelf): String =
        "discover/" + (if (tv) "tv" else "movie") + "?watch_region=US&with_watch_providers=$serviceId" +
            "&with_watch_monetization_types=flatrate&include_adult=false&" + (if (tv) shelf.tv else shelf.movie)

    /** How many titles a shelf shows: 10 for a Top 10, 20 otherwise. */
    fun size(shelf: Shelf): Int = if (shelf.top) 10 else 20
}

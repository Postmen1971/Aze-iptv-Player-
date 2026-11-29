package de.aze.iptv.data

/**
 * „Zuletzt gesehen“ (Aziz 29.11.): Sender, auf denen man mindestens ein paar Sekunden geblieben ist – neueste oben,
 * jeder nur einmal, höchstens [MAX]. Mit einem Knopf alle in die Favoriten übernehmen (ohne Doppelte).
 * Nur Regeln ohne Android (Unit-Test RecentChannelsTest); Speichern/Anzeige in AppController/ChannelOverlay.
 * Erwachsenen-Sender kommen nur hinein, wenn das in den Einstellungen ausdrücklich erlaubt ist.
 */
object RecentChannels {
    const val MAX = 30
    /** wählbare Mindestzeit in Sekunden */
    val SECONDS = listOf(5, 10, 20, 30)

    /** Sender oben einreihen (schon drin → wandert nach oben), höchstens [max] */
    fun add(list: List<String>, key: String, max: Int = MAX): List<String> =
        (listOf(key) + list.filter { it != key }).take(max)

    fun remove(list: List<String>, key: String): List<String> = list.filter { it != key }

    /** Erwachsenen-Sender (Name oder Gruppe) – wie der Erwachsenen-Filter */
    fun isAdult(ch: Channel): Boolean = AdultFilter.isAdult(ch.group) || AdultFilter.isAdult(ch.name)

    /** Darf der Sender in die Liste? */
    fun allowed(ch: Channel, adultAllowed: Boolean): Boolean = adultAllowed || !isAdult(ch)

    /**
     * Alle in die Favoriten: hinten anhängen (in der Reihenfolge der Liste), Sender, die schon Favorit sind, überspringen.
     * Rückgabe: neue Favoritenliste und wie viele dazukamen.
     */
    fun toFavorites(favorites: List<String>, recent: List<String>): Pair<List<String>, Int> {
        val have = favorites.toHashSet()
        val add = recent.filter { have.add(it) }
        return (favorites + add) to add.size
    }
}

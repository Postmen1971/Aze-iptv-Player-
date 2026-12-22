package de.aze.iptv.data

/** Länder-Kürzel vorne im Gruppennamen („DE | Sport“, „[TR] Ulusal“, „UK: News“) – für das farbige Feld in der Gruppenliste */
object GroupCode {
    private val known = setOf(
        "DE", "AT", "CH", "TR", "AZ", "UK", "GB", "EN", "US", "USA", "CA", "AU", "IE", "FR", "BE", "NL", "LU", "IT", "ES", "PT", "PL", "RO", "BG", "GR",
        "HU", "CZ", "SK", "SI", "HR", "RS", "BA", "BIH", "MK", "AL", "XK", "KS", "ME", "EX", "SE", "NO", "DK", "FI", "IS", "EE", "LV", "LT", "UA", "RU",
        "GE", "AM", "AR", "ARA", "MA", "DZ", "TN", "EG", "IL", "IR", "IQ", "KU", "KRD", "AF", "PK", "IN", "BR", "MX", "LAT", "CN", "JP", "KR", "TH", "VN", "PH", "EU",
    )
    private val head = Regex("""^[^\p{L}\p{N}]*([A-Z]{2,3})(?=$|[^\p{L}\p{N}])""")

    fun of(name: String): String? = head.find(name)?.groupValues?.get(1)?.takeIf { it in known }
}

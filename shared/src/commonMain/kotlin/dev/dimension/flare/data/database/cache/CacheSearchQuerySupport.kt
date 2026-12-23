package dev.dimension.flare.data.database.cache

internal object CacheSearchQuerySupport {
    private const val MIN_FTS5_TRIGRAM_LENGTH = 3

    fun toLikePattern(query: String): String =
        buildString(query.length + 2) {
            append('%')
            query.forEach { char ->
                when (char) {
                    '\\', '%', '_' -> {
                        append('\\')
                        append(char)
                    }

                    else -> {
                        append(char)
                    }
                }
            }
            append('%')
        }

    fun toFts5Phrase(query: String): String = "\"${query.replace("\"", "\"\"")}\""

    fun supportsFts5TrigramQuery(trimmedQuery: String): Boolean = trimmedQuery.length >= MIN_FTS5_TRIGRAM_LENGTH
}

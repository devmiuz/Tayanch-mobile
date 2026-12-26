package uz.tayanch.app.data

import uz.tayanch.app.data.dto.InterestDto

/**
 * The learning interests (career fields) a candidate picks during onboarding.
 * Each interest has its own roadmap + content in the mock layer; the user's
 * selected ids drive the Home roadmap, the global quiz, and the Arena deck.
 *
 * Single source of truth shared by onboarding (catalog), the mock backend
 * (what it serves), SecureSessionStore (default when nothing is stored yet),
 * and HomeScreen (switcher labels).
 */
object Interests {

    data class Interest(val id: String, val name: String, val emoji: String)

    val all: List<Interest> = listOf(
        Interest("int-cyber", "Kiberxavfsizlik", "🛡️"),
        Interest("int-python", "Python dasturlash", "🐍"),
        Interest("int-design", "Grafik dizayn", "🎨"),
        Interest("int-android", "Android dasturlash", "🤖"),
    )

    val defaultIds: List<String> = all.map { it.id }

    fun name(id: String): String = all.firstOrNull { it.id == id }?.name ?: id

    fun emoji(id: String): String = all.firstOrNull { it.id == id }?.emoji.orEmpty()

    /** Catalog entries keep their emoji, interests named by the server come as they are; none picked means all. */
    fun resolve(picked: List<InterestDto>, ids: List<String> = emptyList()): List<Interest> =
        picked.map { p -> all.firstOrNull { it.id == p.id } ?: Interest(p.id, p.name, "") }
            .ifEmpty { all.filter { it.id in ids } }
            .ifEmpty { all }
}

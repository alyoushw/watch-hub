package com.alyoushw.watchhub.data

/** Result of asking Claude, or why the app fell back to the offline parser. */
sealed interface AssistantResult {
    data class Understood(val query: SmartQuery, val explanation: String) : AssistantResult

    /** Claude could not be used; [reason] is shown to the user, the offline parser takes over. */
    data class Unavailable(val reason: String) : AssistantResult
}

/**
 * The «smart search with Claude» feature is switched off in the slim build (its library was about 40% of the app's code);
 * the offline [SmartSearch] parser handles every search. The working version is in archive/removed-features/ClaudeAssistant.kt.txt.
 */
@Suppress("UNUSED_PARAMETER")
class ClaudeAssistant(settings: SettingsStore) {
    val isEnabled: Boolean get() = false

    suspend fun interpret(request: String): AssistantResult = AssistantResult.Unavailable("البحث الذكي غير موجود في هذه النسخة")

    suspend fun test(): String = "البحث الذكي غير موجود في هذه النسخة"
}

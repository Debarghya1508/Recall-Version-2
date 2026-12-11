package com.recall.app.core.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation destinations across Recall's 17 screens.
 */
sealed interface RecallRoute {
    @Serializable data object Onboarding : RecallRoute

    @Serializable data object PermissionPrivacy : RecallRoute

    @Serializable data object Home : RecallRoute

    @Serializable data object Indexing : RecallRoute

    @Serializable data object Search : RecallRoute

    @Serializable data class SearchResults(val query: String, val preferContentDate: Boolean = true) : RecallRoute

    @Serializable data class LensDetail(val screenshotId: String, val focusBlockId: String? = null) : RecallRoute

    @Serializable data object Collections : RecallRoute

    @Serializable data class CollectionDetail(val collectionId: String) : RecallRoute

    @Serializable data object Reminders : RecallRoute

    @Serializable data object AskRecall : RecallRoute

    @Serializable data object ConnectedMemories : RecallRoute

    @Serializable data object RecallClean : RecallRoute

    @Serializable data object PrivacySecurity : RecallRoute

    @Serializable data object Settings : RecallRoute

    @Serializable data object HelpAboutLicenses : RecallRoute
}

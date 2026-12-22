package com.example.core.fs

sealed interface BackAction {
    data object ClearSelection : BackAction
    data object CloseSearch : BackAction
    data object NavigateUpDirectory : BackAction
    data object ReturnToHome : BackAction
    data object ExitApp : BackAction
}

object BackNavigationResolver {

    fun resolve(
        isSelectionActive: Boolean,
        isSearchOpen: Boolean,
        isOnHome: Boolean,
        canNavigateUpDirectory: Boolean
    ): BackAction {
        return when {
            isSelectionActive -> BackAction.ClearSelection
            isSearchOpen -> BackAction.CloseSearch
            canNavigateUpDirectory -> BackAction.NavigateUpDirectory
            !isOnHome -> BackAction.ReturnToHome
            else -> BackAction.ExitApp
        }
    }
}

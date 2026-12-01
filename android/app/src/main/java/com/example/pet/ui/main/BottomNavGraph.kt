package com.example.pet.ui.main

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.example.pet.data.AppContainer
import com.example.pet.data.UserRole
import com.example.pet.navigation.Screen
import com.example.pet.ui.components.AdaptivePane
import com.example.pet.ui.volunteerprofile.VolunteerProfileScreen

private const val TAB_FADE_OUT_MS = 90
private const val TAB_FADE_IN_MS = 110

class MainActions(
    val onBackToFeed: () -> Unit,
    val onCreateRequest: () -> Unit,
    val onOpenResponses: (String) -> Unit,
    val onOpenRequestDetails: (String) -> Unit,
    val onPickVolunteerLocation: () -> Unit,
    val onAddPet: () -> Unit,
    val onEditPet: (String) -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenReviews: (String) -> Unit,
    val onOpenChat: (String) -> Unit,
    val onOpenOwnerProfile: (String) -> Unit
)

@Composable
fun BottomNavGraph(
    bottomNavController: NavHostController,
    role: UserRole,
    actions: MainActions,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = bottomNavController,
        startDestination = Screen.Feed.name,
        modifier = modifier,
        enterTransition = { fadeIn(tween(TAB_FADE_IN_MS, delayMillis = TAB_FADE_OUT_MS)) },
        exitTransition = { fadeOut(tween(TAB_FADE_OUT_MS)) },
        popEnterTransition = { fadeIn(tween(TAB_FADE_IN_MS, delayMillis = TAB_FADE_OUT_MS)) },
        popExitTransition = { fadeOut(tween(TAB_FADE_OUT_MS)) }
    ) {
        composable(Screen.Feed.name) {
            AdaptivePane {
                when (role) {
                    UserRole.Owner -> FeedScreen(
                        onCreateClick = actions.onCreateRequest,
                        onRequestClick = actions.onOpenResponses
                    )
                    UserRole.Volunteer -> VolunteerFeedScreen(
                        onRequestClick = actions.onOpenRequestDetails,
                        onPickLocationOnMap = actions.onPickVolunteerLocation,
                        onOpenChat = actions.onOpenChat
                    )
                }
            }
        }

        composable(Screen.Chat.name) {
            AdaptivePane {
                ChatScreen(
                    role = role,
                    onOpenChat = actions.onOpenChat
                )
            }
        }

        composable(Screen.Handbook.name) {
            AdaptivePane {
                HandbookScreen()
            }
        }

        composable(Screen.Profile.name) {
            AdaptivePane {
                when (role) {
                    UserRole.Owner -> ProfileScreen(
                        onOpenSettings = actions.onOpenSettings,
                        onAddPetClick = actions.onAddPet,
                        onPetClick = actions.onEditPet
                    )
                    UserRole.Volunteer -> {
                        val volunteers by AppContainer.volunteers.volunteers.collectAsStateWithLifecycle()
                        val volunteerId = AppContainer.volunteers.currentVolunteerId
                            .ifBlank { volunteers.firstOrNull()?.id.orEmpty() }
                        VolunteerProfileScreen(
                            volunteerId = volunteerId,
                            onAllReviews = actions.onOpenReviews,
                            onOpenSettings = actions.onOpenSettings,
                            onOpenOwner = actions.onOpenOwnerProfile
                        )
                    }
                }
            }
        }
    }
}

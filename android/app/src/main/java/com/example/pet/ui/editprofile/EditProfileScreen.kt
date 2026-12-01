package com.example.pet.ui.editprofile

import com.example.pet.ui.components.ScreenContentInset
import com.example.pet.ui.components.ScreenHorizontalPadding
import com.example.pet.ui.components.FieldError
import com.example.pet.ui.components.FieldHint
import com.example.pet.ui.components.FieldLabel
import com.example.pet.ui.components.ScreenTopGap
import com.example.pet.ui.components.ScrollEndGap
import com.example.pet.ui.components.FormFieldSpacing
import com.example.pet.ui.components.revealEnter
import com.example.pet.ui.components.revealExit
import com.example.pet.ui.components.icon
import com.example.pet.ui.components.serviceLabel
import com.example.pet.data.CareFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.pet.R
import com.example.pet.data.AcceptedPet
import com.example.pet.data.AppContainer
import com.example.pet.data.HomeConditionType
import com.example.pet.data.UserProfile
import com.example.pet.data.UserRole
import com.example.pet.data.repository.AccountExistsException
import com.example.pet.data.toggled
import com.example.pet.ui.components.AppTextField
import com.example.pet.ui.components.AvatarPicker
import com.example.pet.ui.components.FormRules
import com.example.pet.ui.components.HomeConditionSelector
import com.example.pet.ui.components.PhoneVisualTransformation
import com.example.pet.ui.components.PinnedBottomBarLayout
import com.example.pet.ui.components.PrimaryButton
import com.example.pet.ui.components.ScreenHeader
import com.example.pet.ui.components.SelectableChips
import com.example.pet.ui.components.OtherOption
import com.example.pet.ui.components.OtherDetailsField
import com.example.pet.ui.components.adaptiveContentWidth
import com.example.pet.ui.components.clearFocusOnTap
import com.example.pet.ui.components.label
import kotlinx.coroutines.launch
import com.example.pet.ui.components.rememberLeaveGuard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
fun EditProfileScreen(
    role: UserRole,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val profile by AppContainer.profiles.profile(role).collectAsStateWithLifecycle()
    val volunteers by AppContainer.volunteers.volunteers.collectAsStateWithLifecycle()
    val volunteer = if (role == UserRole.Volunteer) {
        volunteers.firstOrNull { it.id == AppContainer.volunteers.currentVolunteerId }
    } else {
        null
    }
    val startAvatar = volunteer?.avatarUri ?: profile.avatarUri
    val startExperience = volunteer?.experience.orEmpty()
    val startAbout = volunteer?.about.orEmpty()
    val startHome = volunteer?.homeConditions?.toSet() ?: emptySet()
    val startAccepted = volunteer?.acceptedPets?.toSet() ?: emptySet()
    val startFormats = volunteer?.formats?.toSet() ?: emptySet()
    val startHomeOther = volunteer?.homeConditionsOther.orEmpty()
    val startAcceptedOther = volunteer?.acceptedPetsOther.orEmpty()

    var name by rememberSaveable { mutableStateOf(profile.name) }
    var avatarUri by rememberSaveable { mutableStateOf(startAvatar) }
    var phone by rememberSaveable { mutableStateOf(profile.phone) }
    var email by rememberSaveable { mutableStateOf(profile.email) }
    var experience by rememberSaveable { mutableStateOf(startExperience) }
    var about by rememberSaveable { mutableStateOf(startAbout) }
    var homeConditions by rememberSaveable { mutableStateOf(startHome) }
    var acceptedPets by rememberSaveable { mutableStateOf(startAccepted) }
    var formats by rememberSaveable { mutableStateOf(startFormats) }
    var homeOther by rememberSaveable { mutableStateOf(startHomeOther) }
    var acceptedOther by rememberSaveable { mutableStateOf(startAcceptedOther) }
    var volunteerSynced by rememberSaveable { mutableStateOf(startAbout.isNotBlank() || startExperience.isNotBlank()) }

    LaunchedEffect(role) {
        if (role == UserRole.Volunteer) AppContainer.volunteers.ensureLoaded()
    }

    LaunchedEffect(volunteer) {
        if (volunteer != null && !volunteerSynced &&
            (volunteer.about.isNotBlank() || volunteer.experience.isNotBlank() || volunteer.acceptedPets.isNotEmpty())
        ) {
            avatarUri = volunteer.avatarUri ?: profile.avatarUri
            experience = volunteer.experience
            about = volunteer.about
            homeConditions = volunteer.homeConditions.toSet()
            acceptedPets = volunteer.acceptedPets.toSet()
            formats = volunteer.formats.toSet()
            homeOther = volunteer.homeConditionsOther
            acceptedOther = volunteer.acceptedPetsOther
            volunteerSynced = true
        }
    }

    var nameError by rememberSaveable { mutableStateOf<Int?>(null) }
    var phoneError by rememberSaveable { mutableStateOf<Int?>(null) }
    var emailError by rememberSaveable { mutableStateOf<Int?>(null) }
    var experienceError by rememberSaveable { mutableStateOf<Int?>(null) }
    var aboutError by rememberSaveable { mutableStateOf<Int?>(null) }
    var acceptedError by rememberSaveable { mutableStateOf(false) }
    var acceptedOtherError by rememberSaveable { mutableStateOf(false) }
    var formatsError by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var saveErrorText by rememberSaveable { mutableStateOf<String?>(null) }

    val hasChanges = name != profile.name ||
            avatarUri != startAvatar ||
            phone != profile.phone ||
            email != profile.email ||
            experience != startExperience ||
            about != startAbout ||
            homeConditions != startHome ||
            acceptedPets != startAccepted ||
            formats != startFormats ||
            homeOther != startHomeOther ||
            acceptedOther != startAcceptedOther
    val leave = rememberLeaveGuard(hasChanges = hasChanges && !saving, onLeave = onBack)

    var confirmEmail by rememberSaveable { mutableStateOf(false) }

    fun submit(emailConfirmed: Boolean = false) {
        if (saving) return
        saveError = false
        saveErrorText = null
        nameError = FormRules.fullNameError(name)
        phoneError = if (phone.length != FormRules.PHONE_LENGTH) R.string.text_3_6 else null
        emailError = when {
            email.isBlank() -> R.string.text_2_10
            !FormRules.isEmailValid(email) -> R.string.text_2_11
            else -> null
        }
        if (volunteer != null) {
            experienceError = if (experience.isBlank()) R.string.text_17_6 else null
            aboutError = FormRules.descriptionError(about, R.string.text_17_7)
            acceptedError = acceptedPets.isEmpty()
            acceptedOtherError = AcceptedPet.Other in acceptedPets && acceptedOther.isBlank()
            formatsError = formats.isEmpty()
        }
        val hasErrors = listOf(nameError, phoneError, emailError, experienceError, aboutError).any { it != null } ||
                acceptedError || acceptedOtherError || formatsError
        if (hasErrors) return
        val normalizedEmail = email.trim()
        if (!emailConfirmed && !normalizedEmail.equals(profile.email, ignoreCase = true)) {
            confirmEmail = true
            return
        }

        focusManager.clearFocus()
        scope.launch {
            saving = true
            val normalizedName = FormRules.normalizeFullName(name)
            if (!normalizedEmail.equals(profile.email, ignoreCase = true)) {
                val emailResult = AppContainer.auth.changeEmail(normalizedEmail)
                if (emailResult.isFailure) {
                    saving = false
                    val err = emailResult.exceptionOrNull()
                    if (err is AccountExistsException) {
                        emailError = R.string.text_17_20
                    } else {
                        saveError = true
                        saveErrorText = if (err is java.io.IOException) null else err?.message
                    }
                    return@launch
                }
            }
            if (normalizedName != profile.name || phone != profile.phone) {
                val remoteProfileResult = AppContainer.auth.updateProfile(normalizedName, phone)
                if (remoteProfileResult.isFailure) {
                    saving = false
                    val err = remoteProfileResult.exceptionOrNull()
                    saveError = true
                    saveErrorText = if (err is java.io.IOException) null else err?.message
                    return@launch
                }
            }
            if (avatarUri != startAvatar) {
                val avatarResult = AppContainer.auth.updateAvatar(avatarUri)
                if (avatarResult.isFailure) {
                    saving = false
                    val err = avatarResult.exceptionOrNull()
                    saveError = true
                    saveErrorText = if (err is java.io.IOException) null else err?.message
                    return@launch
                }
            }
            val finalAvatar = if (avatarUri != startAvatar) {
                AppContainer.profiles.profile(role).value.avatarUri
            } else {
                startAvatar
            }
            val profileResult = AppContainer.profiles.updateProfile(
                role,
                UserProfile(
                    name = normalizedName,
                    phone = phone,
                    email = normalizedEmail.lowercase(Locale.ROOT),
                    avatarUri = finalAvatar,
                    joinedAt = profile.joinedAt
                )
            )
            val result = if (volunteer != null && profileResult.isSuccess) {
                AppContainer.volunteers.update(
                    volunteer.copy(
                        name = normalizedName,
                        phone = phone,
                        avatarUri = finalAvatar,
                        experience = experience.trim(),
                        about = about.trim(),
                        homeConditions = if (CareFormat.AtVolunteer in formats) {
                            HomeConditionType.entries.filter { it in homeConditions }
                        } else {
                            emptyList()
                        },
                        homeConditionsOther = if (CareFormat.AtVolunteer in formats) homeOther.trim() else "",
                        acceptedPets = AcceptedPet.entries.filter { it in acceptedPets },
                        acceptedPetsOther = if (AcceptedPet.Other in acceptedPets) acceptedOther.trim() else "",
                        formats = CareFormat.entries.filter { it in formats }
                    )
                )
            } else {
                profileResult
            }
            saving = false
            if (result.isSuccess) {
                onSaved()
            } else {
                val err = result.exceptionOrNull()
                saveError = true
                saveErrorText = if (err is java.io.IOException) null else err?.message
            }
        }
    }

    val nextField = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })

    if (confirmEmail) {
        AlertDialog(
            onDismissRequest = { confirmEmail = false },
            title = { Text(stringResource(R.string.text_17_15)) },
            text = { Text(stringResource(R.string.text_17_16, email.trim())) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEmail = false
                        submit(emailConfirmed = true)
                    }
                ) {
                    Text(stringResource(R.string.text_4_7))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmail = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clearFocusOnTap(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .adaptiveContentWidth()
                .padding(horizontal = ScreenHorizontalPadding)
        ) {
            ScreenHeader(
                title = stringResource(R.string.text_17_1),
                onBack = leave
            )

            val scrollState = rememberScrollState()
            PinnedBottomBarLayout(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                dividerVisible = scrollState.canScrollForward,
                bottomBar = {
                    if (saveError) {
                        Text(
                            text = saveErrorText ?: stringResource(R.string.common_request_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    PrimaryButton(
                        text = stringResource(R.string.text_4_7),
                        loading = saving,
                        onClick = { submit() }
                    )
                }
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = ScreenContentInset, end = ScreenContentInset, top = ScreenTopGap)
                        .animateContentSize()
                ) {
                    AvatarPicker(
                        name = name,
                        photoUri = avatarUri,
                        onPhotoChange = { avatarUri = it },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    AppTextField(
                        value = name,
                        maxLength = FormRules.NAME_MAX_LENGTH,
                        onValueChange = {
                            name = it
                            nameError = null
                        },
                        placeholder = stringResource(R.string.text_3_2),
                        leadingIcon = Icons.Default.Person,
                        errorText = nameError?.let { stringResource(it) },
                        keyboardActions = nextField
                    )
                    AppTextField(
                        value = phone,
                        onValueChange = { input ->
                            val digits = input.filter(Char::isDigit)
                            val local = if (
                                digits.length > FormRules.PHONE_LENGTH &&
                                (digits.startsWith("7") || digits.startsWith("8"))
                            ) {
                                digits.drop(1)
                            } else {
                                digits
                            }
                            phone = local.take(FormRules.PHONE_LENGTH)
                            phoneError = null
                        },
                        placeholder = stringResource(R.string.text_3_3),
                        leadingIcon = Icons.Default.Phone,
                        visualTransformation = PhoneVisualTransformation(),
                        errorText = phoneError?.let { stringResource(it) },
                        keyboardType = KeyboardType.Phone,
                        keyboardActions = nextField
                    )
                    AppTextField(
                        value = email,
                        onValueChange = {
                            email = it.trim()
                            emailError = null
                        },
                        maxLength = FormRules.EMAIL_MAX_LENGTH,
                        placeholder = stringResource(R.string.text_2_4),
                        leadingIcon = Icons.Default.Email,
                        errorText = emailError?.let { stringResource(it) },
                        keyboardType = KeyboardType.Email,
                        imeAction = if (volunteer != null) ImeAction.Next else ImeAction.Done,
                        keyboardActions = if (volunteer != null) nextField else KeyboardActions(onDone = { submit() })
                    )

                    if (volunteer != null) {
                        Column {
                            FieldLabel(stringResource(R.string.text_17_2), required = true)
                            FieldHint(stringResource(R.string.text_17_19))
                            AppTextField(
                                value = experience,
                                onValueChange = {
                                    experience = it
                                    experienceError = null
                                },
                                placeholder = stringResource(R.string.text_17_8),
                                leadingIcon = Icons.Default.Work,
                                errorText = experienceError?.let { stringResource(it) },
                                keyboardActions = nextField
                            )
                        }

                        Column {
                            FieldLabel(stringResource(R.string.text_13_4), required = true)
                            AppTextField(
                                value = about,
                                onValueChange = {
                                    about = it
                                    aboutError = null
                                },
                                placeholder = stringResource(R.string.text_17_9),
                                errorText = aboutError?.let { stringResource(it, FormRules.DESCRIPTION_MIN_LENGTH) },
                                imeAction = ImeAction.Default,
                                singleLine = false,
                                modifier = Modifier.height(140.dp)
                            )
                        }

                        Column {
                            FieldLabel(stringResource(R.string.text_13_18), required = true)
                            SelectableChips(
                                items = CareFormat.entries,
                                selected = formats,
                                label = { stringResource(it.serviceLabel) },
                                icon = { it.icon },
                                onToggle = { item ->
                                    formats = if (item in formats) formats - item else formats + item
                                    formatsError = false
                                }
                            )
                            FieldError(visible = formatsError, text = stringResource(R.string.text_17_10))
                        }

                        AnimatedVisibility(
                            visible = CareFormat.AtVolunteer in formats,
                            enter = revealEnter(),
                            exit = revealExit()
                        ) {
                            Column {
                                FieldLabel(stringResource(R.string.text_13_5))
                                FieldHint(stringResource(R.string.text_17_14))
                                HomeConditionSelector(
                                    selected = homeConditions,
                                    onToggle = { item -> homeConditions = homeConditions.toggled(item) },
                                    other = OtherOption(
                                        value = homeOther,
                                        onValueChange = { homeOther = it },
                                        placeholder = stringResource(R.string.text_17_21)
                                    )
                                )
                            }
                        }

                        Column {
                            FieldLabel(stringResource(R.string.text_13_6), required = true)
                            SelectableChips(
                                items = AcceptedPet.entries,
                                selected = acceptedPets,
                                label = { stringResource(it.label) },
                                onToggle = { item ->
                                    acceptedPets = if (item in acceptedPets) acceptedPets - item else acceptedPets + item
                                    acceptedError = false
                                    if (item == AcceptedPet.Other) acceptedOtherError = false
                                }
                            )
                            FieldError(visible = acceptedError, text = stringResource(R.string.text_17_10))
                            OtherDetailsField(
                                visible = AcceptedPet.Other in acceptedPets,
                                value = acceptedOther,
                                onValueChange = {
                                    acceptedOther = it
                                    acceptedOtherError = false
                                },
                                placeholder = stringResource(R.string.text_17_22),
                                errorText = if (acceptedOtherError) stringResource(R.string.text_17_23) else null,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(ScrollEndGap - FormFieldSpacing))
                }
            }
        }
    }
}

package com.example.pet.ui.password

import android.widget.Toast
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.example.pet.R
import com.example.pet.data.AppContainer
import com.example.pet.data.repository.AccountNotFoundException
import com.example.pet.data.repository.WrongPasswordException
import com.example.pet.ui.components.AppTextField
import com.example.pet.ui.components.FormHint
import com.example.pet.ui.components.FormRules
import com.example.pet.ui.components.FormScreen
import com.example.pet.ui.components.PasswordField
import com.example.pet.ui.components.PrimaryButton
import com.example.pet.ui.components.showRequestError
import kotlinx.coroutines.launch

@Composable
private fun passwordErrorText(error: Int?): String? = error?.let {
    if (it == R.string.common_min_length) stringResource(it, FormRules.PASSWORD_MIN_LENGTH) else stringResource(it)
}

private fun newPasswordError(password: String): Int? = when {
    password.isEmpty() -> R.string.text_2_12
    password.length < FormRules.PASSWORD_MIN_LENGTH -> R.string.common_min_length
    else -> null
}

private fun repeatError(password: String, repeat: String): Int? = when {
    repeat.isEmpty() -> R.string.text_3_11
    repeat != password -> R.string.text_3_8
    else -> null
}

@Composable
fun ChangePasswordScreen(
    onBack: () -> Unit,
    onForgotPassword: () -> Unit,
    onChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var current by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var currentError by rememberSaveable { mutableStateOf<Int?>(null) }
    var passwordError by rememberSaveable { mutableStateOf<Int?>(null) }
    var repeatErrorRes by rememberSaveable { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun submit() {
        if (saving) return
        currentError = if (current.isEmpty()) R.string.text_18_4 else null
        passwordError = newPasswordError(password) ?: if (password == current) R.string.text_18_5 else null
        repeatErrorRes = repeatError(password, repeat)
        if (currentError != null || passwordError != null || repeatErrorRes != null) return
        focusManager.clearFocus()
        scope.launch {
            saving = true
            val result = AppContainer.auth.changePassword(current, password)
            saving = false
            if (result.isSuccess) {
                Toast.makeText(context, R.string.text_18_8, Toast.LENGTH_SHORT).show()
                onChanged()
            } else {
                val err = result.exceptionOrNull()
                if (err is WrongPasswordException) {
                    currentError = R.string.text_18_6
                } else if (err !is java.io.IOException && !err?.message.isNullOrBlank()) {
                    Toast.makeText(context, err.message, Toast.LENGTH_SHORT).show()
                } else {
                    showRequestError(context)
                }
            }
        }
    }

    val next = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })

    FormScreen(
        title = stringResource(R.string.text_16_3),
        onBack = onBack,
        modifier = modifier,
        button = {
            PrimaryButton(
                text = stringResource(R.string.text_18_7),
                loading = saving,
                onClick = { submit() }
            )
        }
    ) {
        PasswordField(
            value = current,
            onValueChange = {
                current = it
                currentError = null
            },
            placeholder = stringResource(R.string.text_18_1),
            errorText = currentError?.let { stringResource(it) },
            imeAction = ImeAction.Next,
            keyboardActions = next
        )
        PasswordField(
            value = password,
            onValueChange = {
                password = it
                passwordError = null
                repeatErrorRes = null
            },
            placeholder = stringResource(R.string.text_18_2),
            errorText = passwordErrorText(passwordError),
            imeAction = ImeAction.Next,
            keyboardActions = next
        )
        PasswordField(
            value = repeat,
            onValueChange = {
                repeat = it
                repeatErrorRes = null
            },
            placeholder = stringResource(R.string.text_3_7),
            errorText = repeatErrorRes?.let { stringResource(it) },
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { submit() })
        )
        TextButton(
            onClick = onForgotPassword,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(stringResource(R.string.text_18_3))
        }
    }
}

@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit,
    onCodeSent: (target: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var email by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    fun submit() {
        if (sending) return
        errorMessage = null
        error = when {
            email.isBlank() -> R.string.text_2_10
            !FormRules.isEmailValid(email) -> R.string.text_2_11
            else -> null
        }
        if (error != null) return
        val target = email.trim()
        focusManager.clearFocus()
        scope.launch {
            sending = true
            val result = AppContainer.auth.requestPasswordReset(target)
            sending = false
            if (result.isSuccess) {
                onCodeSent(target)
            } else {
                val err = result.exceptionOrNull()
                when {
                    err is AccountNotFoundException -> error = R.string.text_2_17
                    err !is java.io.IOException && !err?.message.isNullOrBlank() -> errorMessage = err.message
                    else -> error = R.string.text_19_5
                }
            }
        }
    }

    FormScreen(
        title = stringResource(R.string.text_19_1),
        onBack = onBack,
        modifier = modifier,
        button = {
            PrimaryButton(
                text = stringResource(R.string.text_19_4),
                loading = sending,
                onClick = { submit() }
            )
        }
    ) {
        FormHint(stringResource(R.string.text_19_2))
        AppTextField(
            value = email,
            maxLength = FormRules.EMAIL_MAX_LENGTH,
            onValueChange = {
                email = it.trim()
                error = null
                errorMessage = null
            },
            placeholder = stringResource(R.string.text_2_4),
            leadingIcon = Icons.Default.Email,
            errorText = errorMessage ?: error?.let { stringResource(it) },
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { submit() })
        )
    }
}

@Composable
fun ResetPasswordScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var passwordError by rememberSaveable { mutableStateOf<Int?>(null) }
    var passwordErrorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var repeatErrorRes by rememberSaveable { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun submit() {
        if (saving) return
        passwordErrorMessage = null
        passwordError = newPasswordError(password)
        repeatErrorRes = repeatError(password, repeat)
        if (passwordError != null || repeatErrorRes != null) return
        focusManager.clearFocus()
        scope.launch {
            saving = true
            val result = AppContainer.auth.resetPassword(password)
            saving = false
            if (result.isSuccess) {
                onDone()
            } else {
                val err = result.exceptionOrNull()
                if (err !is java.io.IOException && !err?.message.isNullOrBlank()) {
                    passwordErrorMessage = err.message
                } else {
                    passwordError = R.string.text_19_5
                }
            }
        }
    }

    FormScreen(
        title = stringResource(R.string.text_20_1),
        onBack = onBack,
        modifier = modifier,
        button = {
            PrimaryButton(
                text = stringResource(R.string.text_18_7),
                loading = saving,
                onClick = { submit() }
            )
        }
    ) {
        FormHint(stringResource(R.string.text_20_2))
        PasswordField(
            value = password,
            onValueChange = {
                password = it
                passwordError = null
                passwordErrorMessage = null
                repeatErrorRes = null
            },
            placeholder = stringResource(R.string.text_18_2),
            errorText = passwordErrorMessage ?: passwordErrorText(passwordError),
            imeAction = ImeAction.Next,
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
        )
        PasswordField(
            value = repeat,
            onValueChange = {
                repeat = it
                repeatErrorRes = null
            },
            placeholder = stringResource(R.string.text_3_7),
            errorText = repeatErrorRes?.let { stringResource(it) },
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { submit() })
        )
    }
}

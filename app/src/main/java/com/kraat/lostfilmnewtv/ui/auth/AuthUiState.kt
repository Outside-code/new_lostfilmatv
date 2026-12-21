package com.kraat.lostfilmnewtv.ui.auth

import androidx.annotation.StringRes

sealed interface AuthUiState {
    data object Idle : AuthUiState
    data object CreatingCode : AuthUiState
    data class EnterCredentials(
        val captchaImage: ByteArray? = null,
        @param:StringRes val messageRes: Int? = null,
        val submitting: Boolean = false,
    ) : AuthUiState
    data class WaitingForPhoneLan(val url: String) : AuthUiState
    data object Authenticated : AuthUiState
    data class Expired(@param:StringRes val messageRes: Int) : AuthUiState
    data class RecoverableError(@param:StringRes val messageRes: Int) : AuthUiState
}

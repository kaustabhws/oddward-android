package com.oddward.app.account

enum class AccountIssue {
    EmailRequired, EmailInvalid, PasswordRequired, PasswordTooShort,
    PasswordNeedsNumber, PasswordTooLong, PasswordMismatch, TermsRequired,
}

private val EmailPattern = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

fun validateEmail(email: String): AccountIssue? = when {
    email.isBlank() -> AccountIssue.EmailRequired
    email.trim().length > 254 || !EmailPattern.matches(email.trim()) -> AccountIssue.EmailInvalid
    else -> null
}

fun validateSignIn(email: String, password: String): AccountIssue? = validateEmail(email) ?: when {
    password.isEmpty() -> AccountIssue.PasswordRequired
    password.length > 4096 -> AccountIssue.PasswordTooLong
    else -> null
}

fun validateSignUp(email: String, password: String, confirmation: String, agreed: Boolean): AccountIssue? =
    validateEmail(email) ?: when {
        password.isEmpty() -> AccountIssue.PasswordRequired
        password.length < 10 -> AccountIssue.PasswordTooShort
        password.length > 4096 -> AccountIssue.PasswordTooLong
        !password.any { it in '0'..'9' } -> AccountIssue.PasswordNeedsNumber
        password != confirmation -> AccountIssue.PasswordMismatch
        !agreed -> AccountIssue.TermsRequired
        else -> null
    }

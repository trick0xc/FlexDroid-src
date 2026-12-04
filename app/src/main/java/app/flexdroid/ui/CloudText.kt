package app.flexdroid.ui

import android.content.Context
import app.flexdroid.R
import app.flexdroid.data.Cloud

/** Turns the server's error codes into something a person can act on. */
object CloudText {

    fun of(context: Context, error: Throwable?): String {
        val code = error?.message.orEmpty()
        val known = when {
            code == Cloud.NOT_SIGNED_IN -> R.string.err_not_signed_in
            code.startsWith("EMAIL_EXISTS") -> R.string.err_email_exists
            code.startsWith("INVALID_LOGIN_CREDENTIALS") || code.startsWith("INVALID_PASSWORD") ||
                code.startsWith("EMAIL_NOT_FOUND") -> R.string.err_bad_login
            code.startsWith("WEAK_PASSWORD") -> R.string.err_weak_password
            code.startsWith("INVALID_EMAIL") || code.startsWith("MISSING_EMAIL") -> R.string.err_bad_email
            code.startsWith("MISSING_PASSWORD") -> R.string.err_weak_password
            code.startsWith("TOO_MANY_ATTEMPTS") -> R.string.err_too_many
            code.startsWith("CONFIGURATION_NOT_FOUND") || code.startsWith("OPERATION_NOT_ALLOWED") ->
                R.string.err_not_configured
            code == Cloud.NOT_VERIFIED -> R.string.err_not_verified
            code == Cloud.NO_NAME -> R.string.err_no_name
            code == Cloud.NAME_TAKEN -> R.string.err_name_taken
            code == Cloud.BAD_NAME -> R.string.err_bad_name
            code == Cloud.GONE -> R.string.err_gone
            code == Cloud.DAILY_LIMIT -> R.string.err_daily_limit
            code == Cloud.ALREADY_REPORTED -> R.string.err_already_reported
            code == "PERMISSION_DENIED" -> R.string.err_denied
            code == "TOO_LARGE" -> R.string.err_too_large
            else -> null
        }
        return if (known != null) context.getString(known) else context.getString(R.string.cloud_failed, code.ifEmpty { "?" })
    }
}

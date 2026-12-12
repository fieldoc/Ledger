@file:Suppress("DEPRECATION") // GoogleSignIn is deprecated; the pin to play-services-auth 21.6.0 is the owner's call.

package com.example.todowallapp.auth

import android.accounts.Account
import com.google.android.gms.auth.api.signin.GoogleSignInAccount

/**
 * The signed-in Google account as the rest of the app sees it.
 *
 * It wraps [GoogleSignInAccount] so that the deprecated sign-in type never leaves the `auth`
 * package. Equality follows the wrapped account, so a state holding one compares the same way
 * it did when it held the Google type directly.
 */
class SignedInAccount internal constructor(internal val google: GoogleSignInAccount) {

    val email: String? get() = google.email

    val displayName: String? get() = google.displayName

    /** The platform account the Tasks and Calendar clients authorize against. */
    val androidAccount: Account? get() = google.account

    override fun equals(other: Any?): Boolean =
        this === other || (other is SignedInAccount && google == other.google)

    override fun hashCode(): Int = google.hashCode()
}

package com.duoplay.app.core.util

/**
 * Links the app opens in the browser (Phase 7). Pure Kotlin, so it is
 * covered by the standalone unit tests.
 *
 * Both pages are hosted on GitHub Pages from this repository
 * (Abdullah-584/duo-play, public): the publishable files are
 * docs/privacy-policy.html and docs/account-deletion.html.
 *
 * ACTION FOR MUHAMMAD: these URLs go live only after BOTH of these
 * happen — (1) the two HTML files in docs are pushed to main,
 * and (2) GitHub Pages is enabled in the repo under
 * Settings -> Pages -> Build and deployment -> Deploy from a branch,
 * branch "main", folder "/docs". Until then the URLs below will 404.
 * Once Pages is on, open both URLs in a browser to confirm they load
 * before submitting to Play Console, and put the same two URLs in the
 * Play Console store listing (privacy policy field and the
 * data-deletion field).
 */
object AppLinks {

    /**
     * Privacy policy URL shown in Settings ("Privacy policy").
     * Play Console requires a working privacy policy URL in the store
     * listing AND in the app for any app that collects personal data.
     * Source file: docs/privacy-policy.html.
     */
    const val PRIVACY_POLICY_URL =
        "https://abdullah-584.github.io/duo-play/privacy-policy.html"

    /**
     * Web account-deletion page URL (Play's data-deletion
     * requirement: users must be able to request deletion from the
     * web as well as in-app). Source file: docs/account-deletion.html
     * (docs/account-deletion-page.md is the matching text version).
     */
    const val ACCOUNT_DELETION_URL =
        "https://abdullah-584.github.io/duo-play/account-deletion.html"
}

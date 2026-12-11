package com.duoplay.app.core.util

/**
 * Links the app opens in the browser (Phase 7). Pure Kotlin, so it is
 * covered by the standalone unit tests.
 *
 * PLACEHOLDER — Muhammad must host both pages and replace these
 * URLs before release (see docs/account-deletion-page.md and
 * README "Phase 7", and supabase/SETUP.md step 7). The app ships
 * with the placeholder on purpose rather than a dead link: a
 * placeholder that is visibly wrong is easier to catch in review
 * than a plausible-looking URL that points nowhere.
 */
object AppLinks {

    /**
     * Privacy policy URL shown in Settings ("Privacy policy").
     * Replace with the real hosted policy URL, e.g.
     * `https://duoplay.example.com/privacy-policy`. Play Console
     * requires a working privacy policy URL in the store listing
     * AND in the app for any app that collects personal data or
     * shows ads.
     */
    const val PRIVACY_POLICY_URL = "https://example.com/duoplay/privacy-policy"

    /**
     * Web account-deletion page URL (Play's data-deletion
     * requirement: users must be able to request deletion from the
     * web as well as in-app). The page text lives in
     * docs/account-deletion-page.md. Replace with the real hosted
     * URL, e.g. `https://duoplay.example.com/delete-account`.
     */
    const val ACCOUNT_DELETION_URL = "https://example.com/duoplay/delete-account"
}

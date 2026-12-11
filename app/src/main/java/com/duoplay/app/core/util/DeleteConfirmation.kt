package com.duoplay.app.core.util

/**
 * Account-deletion confirmation rule (Phase 7). Pure Kotlin, no
 * Android imports, so it is covered by the standalone unit tests.
 *
 * Deleting an account is permanent (server rows + the auth user are
 * removed by `delete_my_account`, see supabase/migration_phase5.sql),
 * so the Settings flow asks the user to type the word DELETE — the
 * same type-to-confirm pattern Play's data-deletion guidance expects.
 * The comparison is exact after trimming; anything else (including
 * "delete" in lowercase) does not confirm, so an accidental tap
 * cannot delete the account.
 */
object DeleteConfirmation {

    /** The exact word the user must type to confirm account deletion. */
    const val CONFIRM_WORD = "DELETE"

    /** True only when [input] is exactly [CONFIRM_WORD] after trimming. */
    fun isConfirmed(input: String): Boolean = input.trim() == CONFIRM_WORD
}

package com.duoplay.app.core.util

import java.net.URI

/**
 * Pure parsing for the `duoplay://join/CODE` deep link (Phase 5).
 * No Android imports, so the routing decision is unit-testable.
 *
 * A link is a join link when its scheme is `duoplay` and its host is
 * `join` (both case-insensitive) and it carries exactly one path
 * segment — the invite code. [parseJoinCode] returns the code
 * uppercased, or null when the link is not a join link at all. It
 * does NOT check the code's length or characters: that validation
 * lives in [com.duoplay.app.presentation.viewmodel.PairingViewModel.joinWithCode],
 * which already shows "Enter the 6 character invite code." for a
 * wrong-length code and the server's error for a used/expired one —
 * so a malformed link still reaches the pairing screen with a real
 * error instead of being silently dropped.
 */
object JoinDeepLink {

    /** True when [uri] is a `duoplay://join/...` link (shape only, code not validated). */
    fun isJoinLink(uri: String): Boolean = parseJoinCode(uri) != null

    /**
     * The invite code from a `duoplay://join/CODE` link, uppercased,
     * or null when [uri] is not a join link (wrong scheme/host, no
     * code segment, or unparseable).
     */
    fun parseJoinCode(uri: String): String? {
        val parsed = runCatching { URI(uri.trim()) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("duoplay", ignoreCase = true)) return null
        if (!parsed.host.equals("join", ignoreCase = true)) return null
        val segment = parsed.path?.trim('/')?.takeIf { it.isNotEmpty() } ?: return null
        // Only the first segment is the code; anything after it is ignored.
        val code = segment.substringBefore('/').trim()
        return code.takeIf { it.isNotEmpty() }?.uppercase()
    }
}

package com.muthukumar.echo.capture

import com.muthukumar.echo.engine.FieldInfo

enum class CaptureMode { DENYLIST, ALLOWLIST }

/**
 * Which apps messages may be captured from.
 *
 * Banking, UPI, wallet, authenticator and password-manager apps are denied by default: the known
 * packages in the shared rules, plus any package whose name contains one of the deny keywords, so
 * apps installed later are covered too. The user can add apps ([denied]), take a default off
 * ([undenied]), or switch to [CaptureMode.ALLOWLIST] and capture only from [allowed] apps.
 */
data class AppPolicy(
    val mode: CaptureMode = CaptureMode.DENYLIST,
    val denied: Set<String> = emptySet(),
    val undenied: Set<String> = emptySet(),
    val allowed: Set<String> = emptySet(),
    val ownPackages: Set<String> = emptySet(),
    val rules: CaptureRules = CaptureRules.bundled,
) {
    private val keywords = rules.android.denyKeywords.map { it.lowercase() }
    private val known = rules.android.denyPackages.toSet()

    fun deniedByDefault(pkg: String): Boolean {
        if (pkg in known) return true
        val segments = pkg.lowercase().split('.', '_')
        // Long keywords match anywhere in a segment ("icicibankimobile"); short ones ("upi") only at
        // a segment's start or end, so "cupid" stays allowed.
        return keywords.any { k ->
            segments.any { s -> if (k.length >= 4) k in s else s.startsWith(k) || s.endsWith(k) }
        }
    }

    fun isDenied(pkg: String): Boolean =
        pkg in denied || (deniedByDefault(pkg) && pkg !in undenied)

    fun allows(pkg: String): Boolean {
        if (pkg.isBlank() || pkg in ownPackages) return false
        if (isDenied(pkg)) return false
        return mode == CaptureMode.DENYLIST || pkg in allowed
    }
}

/** Everything that must be true for a field's text to be captured. When in doubt, don't. */
object PrivacyRules {
    fun mayCapture(field: FieldInfo, policy: AppPolicy, captureOn: Boolean, incognito: Boolean): Boolean =
        captureOn && !incognito && field.mayCapture && policy.allows(field.packageName)
}

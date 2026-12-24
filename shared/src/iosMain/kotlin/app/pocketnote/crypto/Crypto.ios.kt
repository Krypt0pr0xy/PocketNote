@file:OptIn(ExperimentalForeignApi::class)

package app.pocketnote.crypto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

/** iPhone: reines Kotlin (gegen BouncyCastle geprüft), Zufall vom System (SecRandomCopyBytes). */
actual fun defaultCryptoBackend(): CryptoBackend = PureBackend { n ->
    val b = ByteArray(n)
    if (n > 0) {
        val rc = b.usePinned { SecRandomCopyBytes(kSecRandomDefault, n.convert(), it.addressOf(0)) }
        check(rc == errSecSuccess) { "Kein Zufall vom System" }
    }
    b
}

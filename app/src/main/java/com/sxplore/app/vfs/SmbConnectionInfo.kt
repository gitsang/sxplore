package com.sxplore.app.vfs

import kotlinx.serialization.Serializable

/**
 * SMB connection settings. id is used for persistence and deduplication.
 */
@Serializable
data class SmbConnectionInfo(
    val id: String = "",
    val name: String,
    val host: String,
    val port: Int = 445,
    val share: String,
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    /** DNS address family: "auto" (race probes), "ipv4" (A only), "ipv6" (AAAA only). */
    val addressFamily: String = "auto",
) {
    val displayHost: String get() = if (port == 445) host else "$host:$port"
}

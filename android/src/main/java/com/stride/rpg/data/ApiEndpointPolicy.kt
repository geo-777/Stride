package com.stride.rpg.data

import java.net.URI

/** USB development may use loopback HTTP; shipped builds require HTTPS. */
internal fun allowedApiEndpoint(value: String, debug: Boolean): Boolean = runCatching {
    val uri = URI(value)
    uri.userInfo == null && uri.host != null && uri.rawQuery == null && uri.rawFragment == null &&
        (uri.scheme.equals("https", ignoreCase = true) ||
            (debug && uri.scheme.equals("http", ignoreCase = true) && uri.host in setOf("127.0.0.1", "localhost")))
}.getOrDefault(false)

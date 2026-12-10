package com.stride.rpg.data

import org.junit.Assert.*
import org.junit.Test

class ApiEndpointPolicyTest {
    @Test fun releaseRequiresHttps() {
        assertTrue(allowedApiEndpoint("https://api.example.com", false))
        assertFalse(allowedApiEndpoint("http://127.0.0.1:18080", false))
        assertFalse(allowedApiEndpoint("http://api.example.com", true))
    }
    @Test fun debugAllowsOnlyExactLoopback() {
        assertTrue(allowedApiEndpoint("http://127.0.0.1:18080", true))
        assertTrue(allowedApiEndpoint("http://localhost:18080", true))
        assertFalse(allowedApiEndpoint("http://localhost.evil.com", true))
        assertFalse(allowedApiEndpoint("http://localhost@evil.com", true))
        assertFalse(allowedApiEndpoint("https://", true))
        assertFalse(allowedApiEndpoint("https://api.example.com?x=1", true))
    }
}

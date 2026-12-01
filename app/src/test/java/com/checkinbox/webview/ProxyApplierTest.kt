package com.checkinbox.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxyApplierTest {

    @Test
    fun bare_host_port_defaults_to_http() {
        assertEquals("http://127.0.0.1:7890", ProxyApplier.normalize("127.0.0.1:7890"))
    }

    @Test
    fun explicit_scheme_is_kept() {
        assertEquals("socks5://10.0.0.2:1080", ProxyApplier.normalize("socks5://10.0.0.2:1080"))
        assertEquals("http://proxy.local:8080", ProxyApplier.normalize("http://proxy.local:8080"))
    }

    @Test
    fun blank_spec_is_rejected() {
        assertNull(ProxyApplier.normalize(""))
        assertNull(ProxyApplier.normalize("   "))
    }

    @Test
    fun whitespace_is_trimmed() {
        assertEquals("http://127.0.0.1:7890", ProxyApplier.normalize("  127.0.0.1:7890  "))
    }
}

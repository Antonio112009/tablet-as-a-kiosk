package app.tabletkiosk

import app.tabletkiosk.browser.UrlRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRulesTest {

    private val tile = listOf("https://shop.example.com/start")

    @Test
    fun `start host is always allowed`() {
        val r = UrlRules(emptyList(), tile)
        assertTrue(r.allows("https://shop.example.com/anything?x=1"))
        assertFalse(r.allows("https://evil.com/"))
        assertFalse(r.allows("https://sub.shop.example.com/"))
    }

    @Test
    fun `exact host`() {
        val r = UrlRules(listOf("pay.example.org"), tile)
        assertTrue(r.allows("https://pay.example.org/checkout"))
        assertTrue(r.allows("http://pay.example.org/"))
        assertFalse(r.allows("https://x.pay.example.org/"))
    }

    @Test
    fun `wildcard subdomains`() {
        val r = UrlRules(listOf("*.example.net"), emptyList())
        assertTrue(r.allows("https://a.example.net/"))
        assertTrue(r.allows("https://a.b.example.net/"))
        assertTrue(r.allows("https://example.net/"))
        assertFalse(r.allows("https://badexample.net/"))
    }

    @Test
    fun `path prefix`() {
        val r = UrlRules(listOf("example.com/menu/*"), emptyList())
        assertTrue(r.allows("https://example.com/menu/"))
        assertTrue(r.allows("https://example.com/menu/pizza"))
        assertTrue(r.allows("https://example.com/menu"))
        assertFalse(r.allows("https://example.com/admin"))
    }

    @Test
    fun `scheme restriction and foreign schemes`() {
        val r = UrlRules(listOf("https://secure.example.com"), emptyList())
        assertTrue(r.allows("https://secure.example.com/"))
        assertFalse(r.allows("http://secure.example.com/"))
        assertFalse(UrlRules(listOf("example.com"), emptyList()).allows("intent://example.com#Intent;end"))
        assertFalse(UrlRules(listOf("example.com"), emptyList()).allows("tel:123"))
        assertFalse(UrlRules(listOf("example.com"), emptyList()).allows("not a url"))
    }

    @Test
    fun `case insensitive host`() {
        assertTrue(UrlRules(listOf("Shop.Example.COM"), emptyList()).allows("https://SHOP.example.com/"))
    }

    @Test
    fun `origin helpers`() {
        assertEquals("https://shop.example.com", UrlRules.originOf("https://shop.example.com/a/b?c"))
        assertEquals("https://h:8443", UrlRules.originOf("https://h:8443/x"))
        assertNull(UrlRules.originOf("garbage"))
        assertEquals(
            setOf("https://a.com", "https://b.com", "https://*.c.com"),
            UrlRules.originRules(listOf("https://a.com/", "b.com", "*.c.com"), emptyList()),
        )
        assertEquals(setOf("https://shop.example.com"), UrlRules.originRules(emptyList(), tile))
    }

    @Test
    fun `local network hosts`() {
        assertTrue(UrlRules.isLocalNetworkHost("192.168.1.10"))
        assertTrue(UrlRules.isLocalNetworkHost("172.20.0.1"))
        assertTrue(UrlRules.isLocalNetworkHost("homeassistant.local"))
        assertFalse(UrlRules.isLocalNetworkHost("172.40.0.1"))
        assertFalse(UrlRules.isLocalNetworkHost("example.com"))
    }
}

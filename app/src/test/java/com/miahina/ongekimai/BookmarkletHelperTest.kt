package com.miahina.ongekimai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkletHelperTest {
    @Test
    fun normalizeBookmarklet_stripsPrefixAndPreservesPlusAndModulo() {
        assertEquals(
            "var a=1+2;var b=5%3;",
            BookmarkletHelper.normalizeBookmarklet("javascript:var%20a=1+2;var%20b=5%3;")
        )
        assertEquals(
            "alert('テスト');",
            BookmarkletHelper.normalizeBookmarklet("  JAVASCRIPT: alert('%E3%83%86%E3%82%B9%E3%83%88');  ")
        )
        assertEquals(
            "console.log(1 + 2);",
            BookmarkletHelper.normalizeBookmarklet("console.log(1 + 2);")
        )
    }

    @Test
    fun escapeJsString_escapesSpecialCharacters() {
        assertEquals(
            "a\\\\b\\'c\\\"d\\ne\\rf\\tg\\u2028h\\u2029i",
            BookmarkletHelper.escapeJsString("a\\b'c\"d\ne\rf\tg\u2028h\u2029i")
        )
    }

    @Test
    fun buildAutoLoginScript_escapesQuotesAndDispatchesEvents() {
        val script = BookmarkletHelper.buildAutoLoginScript("user'1", "p\\a\"s\ns")
        assertTrue(script.contains("id.value = 'user\\'1';"))
        assertTrue(script.contains("p.value = 'p\\\\a\\\"s\\ns';"))
        assertTrue(script.contains("dispatchEvent(new Event('input'"))
        assertTrue(script.contains("dispatchEvent(new Event('change'"))
    }
}

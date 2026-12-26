package com.miahina.ongekimai

import java.io.ByteArrayOutputStream

/**
 * ブックマークレット正規化・JS文字列エスケープ・自動ログインスクリプト生成ユーティリティ。
 */
object BookmarkletHelper {

    fun normalizeBookmarklet(rawInput: String): String {
        var code = rawInput.trim()
        if (code.startsWith("javascript:", ignoreCase = true)) {
            code = code.substring(11).trim()
        }
        return if (code.contains('%')) {
            decodePercentEncoding(code)
        } else {
            code
        }
    }

    /**
     * URLDecoder と異なり '+' をスペースに変換せず、不正な '%'（剰余演算子など）も保持する
     * 安全な RFC 3986 パーセントデコーダー。
     */
    private fun decodePercentEncoding(input: String): String {
        val output = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '%' && i + 2 < input.length) {
                val hi = hexDigitValue(input[i + 1])
                val lo = hexDigitValue(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    output.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val charBytes = c.toString().toByteArray(Charsets.UTF_8)
            output.write(charBytes, 0, charBytes.size)
            i++
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun hexDigitValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    fun escapeJsString(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '\'' -> append("\\'")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> append(ch)
            }
        }
    }

    fun buildAutoLoginScript(segaId: String, password: String): String {
        val escapedId = escapeJsString(segaId)
        val escapedPass = escapeJsString(password)
        return """
            (function() {
                var p = document.querySelector('input[name="password"]') || document.querySelector('input[type="password"]');
                if (!p) return;
                var scope = p.form || document;
                var id = scope.querySelector('input[name="segaId"]')
                    || scope.querySelector('input[name="sid"]')
                    || scope.querySelector('input[type="text"]')
                    || document.querySelector('input[name="segaId"]')
                    || document.querySelector('input[name="sid"]');
                if (!id) return;
                id.value = '$escapedId';
                p.value = '$escapedPass';
                id.dispatchEvent(new Event('input', { bubbles: true }));
                id.dispatchEvent(new Event('change', { bubbles: true }));
                p.dispatchEvent(new Event('input', { bubbles: true }));
                p.dispatchEvent(new Event('change', { bubbles: true }));
            })();
        """.trimIndent()
    }

    fun buildBase64EvalScript(base64Utf8: String, errorPrefix: String): String {
        val escapedErrorPrefix = escapeJsString(errorPrefix)
        return """
            (function() {
                try {
                    var s = atob('$base64Utf8');
                    var bytes = new Uint8Array(s.length);
                    for (var i = 0; i < s.length; i++) {
                        bytes[i] = s.charCodeAt(i);
                    }
                    var code = new TextDecoder('utf-8').decode(bytes);
                    eval(code);
                } catch (e) {
                    var msg = '$escapedErrorPrefix' + (e && e.message ? e.message : String(e));
                    console.error(msg, e);
                    if (window.AndroidBridge && window.AndroidBridge.logError) window.AndroidBridge.logError(msg);
                    if (window.AndroidBridge && window.AndroidBridge.showToast) window.AndroidBridge.showToast(msg);
                }
            })();
        """.trimIndent()
    }
}

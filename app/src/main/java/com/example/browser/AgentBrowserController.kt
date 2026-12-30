package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

data class AgentBrowserState(
    val url: String = "https://chatgpt.com",
    val title: String = "Agent Browser",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val desktopMode: Boolean = false,
    val lastAgentAction: String = "",
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
)

/**
 * Singleton persistent WebView controller that lets Alexa see DOM elements, click,
 * type/paste into React/ProseMirror/CodeMirror editors (ChatGPT, Claude, Supabase, GitHub),
 * submit prompts, toggle desktop layout, capture screenshots for Vision, and eval safe JS.
 *
 * Keeps cookies/sessions alive across tabs so the user logs in only once.
 */
object AgentBrowserController {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var appContext: Context? = null
    private var webView: WebView? = null
    private var defaultMobileUa: String = ""

    private val _state = MutableStateFlow(AgentBrowserState())
    val state: StateFlow<AgentBrowserState> = _state.asStateFlow()

    /** Incremented whenever Alexa invokes a browser tool so the UI can surface/open the live Browser. */
    private val _openBrowserRequestSeq = MutableStateFlow(0L)
    val openBrowserRequestSeq: StateFlow<Long> = _openBrowserRequestSeq.asStateFlow()

    fun consumeOpenRequest() {
        _openBrowserRequestSeq.value = 0L
    }

    fun requestOpenBrowser() {
        _openBrowserRequestSeq.value = System.currentTimeMillis()
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun ensureWebView(context: Context): WebView {
        val ctx = context.applicationContext
        appContext = ctx
        webView?.let { return it }

        val wv = WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                defaultMobileUa = userAgentString
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    return !(u.startsWith("https://") || u.startsWith("http://") || u.startsWith("about:"))
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    _state.value = _state.value.copy(
                        url = url.orEmpty(),
                        isLoading = true,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                    )
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    CookieManager.getInstance().flush()
                    _state.value = _state.value.copy(
                        url = url.orEmpty(),
                        title = view?.title.orEmpty().ifBlank { url.orEmpty() },
                        isLoading = false,
                        progress = 100,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                    )
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    _state.value = _state.value.copy(
                        progress = newProgress,
                        isLoading = newProgress in 1..99,
                    )
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        _state.value = _state.value.copy(title = title)
                    }
                }
            }
        }
        webView = wv
        return wv
    }

    fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        return when {
            t.isBlank() -> "https://chatgpt.com"
            t.equals("supabase", true) -> "https://supabase.com/dashboard/projects"
            t.equals("chatgpt", true) -> "https://chatgpt.com"
            t.equals("claude", true) -> "https://claude.ai"
            t.equals("gemini", true) -> "https://gemini.google.com"
            t.equals("github", true) -> "https://github.com"
            t.startsWith("https://", true) || t.startsWith("http://", true) -> t
            else -> "https://$t"
        }
    }

    suspend fun openUrl(context: Context, rawUrl: String, desktopMode: Boolean? = null, openUi: Boolean = true): String {
        val target = normalizeUrl(rawUrl)
        if (!target.startsWith("https://") && !target.startsWith("http://")) {
            return "Blocked unsupported URL scheme: $target"
        }
        setStatus("Opening $target…")
        if (openUi) requestOpenBrowser()

        withContext(Dispatchers.Main) {
            val wv = ensureWebView(context)
            if (desktopMode != null && desktopMode != _state.value.desktopMode) {
                applyDesktopModeInternal(wv, desktopMode)
            }
            wv.loadUrl(target)
        }
        // Give page a brief window to start and finish initial load.
        val deadline = System.currentTimeMillis() + 8_000L
        delay(600L)
        while (_state.value.isLoading && System.currentTimeMillis() < deadline) {
            delay(350L)
        }
        delay(450L)
        setStatus("Opened ${_state.value.title.ifBlank { target }}")
        return readDom(context)
    }

    suspend fun setDesktopMode(context: Context, enabled: Boolean): String = withContext(Dispatchers.Main) {
        val wv = ensureWebView(context)
        applyDesktopModeInternal(wv, enabled)
        wv.reload()
        setStatus(if (enabled) "Desktop mode ON (reloading)" else "Mobile mode ON (reloading)")
        "Switched Agent Browser to ${if (enabled) "Desktop" else "Mobile"} mode and reloaded."
    }

    private fun applyDesktopModeInternal(wv: WebView, enabled: Boolean) {
        wv.settings.userAgentString = if (enabled) DESKTOP_UA else defaultMobileUa
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        _state.value = _state.value.copy(desktopMode = enabled)
    }

    fun goBack() {
        mainHandler.post { webView?.takeIf { it.canGoBack() }?.goBack() }
    }

    fun goForward() {
        mainHandler.post { webView?.takeIf { it.canGoForward() }?.goForward() }
    }

    fun reload() {
        mainHandler.post { webView?.reload() }
    }

    suspend fun readDom(context: Context): String {
        setStatus("Inspecting page elements…")
        val raw = evalJsRaw(context, DOM_INDEX_SCRIPT) ?: return "Agent Browser not ready yet."
        val cleaned = unquoteJsResult(raw)
        if (cleaned.isBlank() || cleaned == "null") {
            return "Page ${_state.value.url} is still loading or empty."
        }
        return cleaned.take(5500)
    }

    suspend fun clickElement(context: Context, elementId: Int): String {
        setStatus("Clicking element [$elementId]…")
        requestOpenBrowser()
        val js = """
            (function() {
              const el = document.querySelector('[data-alexa-id="$elementId"]');
              if (!el) return 'ERR: Element [$elementId] not found. Call browser_read first.';
              el.scrollIntoView({behavior:'instant', block:'center', inline:'center'});
              try { el.focus(); } catch(e) {}
              ['pointerdown','mousedown','pointerup','mouseup','click'].forEach(ev => {
                el.dispatchEvent(new MouseEvent(ev, {bubbles:true, cancelable:true, view:window}));
              });
              try { el.click(); } catch(e) {}
              const lbl = (el.innerText || el.getAttribute('aria-label') || el.placeholder || el.tagName).toString().trim().slice(0,60);
              return 'OK: Clicked [$elementId] ' + lbl;
            })();
        """.trimIndent()
        val out = unquoteJsResult(evalJsRaw(context, js).orEmpty())
        delay(500L)
        return out.ifBlank { "Click dispatched on [$elementId]." }
    }

    suspend fun typeIntoElement(
        context: Context,
        elementId: Int,
        text: String,
        submit: Boolean,
    ): String {
        setStatus("Typing into [$elementId]${if (submit) " & submitting" else ""}…")
        requestOpenBrowser()
        val quotedText = JSONObject.quote(text)
        val js = """
            (function() {
              const el = document.querySelector('[data-alexa-id="$elementId"]');
              if (!el) return 'ERR: Element [$elementId] not found. Call browser_read first.';
              el.scrollIntoView({behavior:'instant', block:'center'});
              if (el.type === 'password') return 'ERR: Password field blocked for security. Ask the user to type their password.';
              el.focus();
              const val = $quotedText;
              const tag = (el.tagName || '').toUpperCase();
              if (el.isContentEditable || el.getAttribute('contenteditable') === 'true') {
                try {
                  const sel = window.getSelection();
                  const range = document.createRange();
                  range.selectNodeContents(el);
                  sel.removeAllRanges();
                  sel.addRange(range);
                  document.execCommand('delete', false, null);
                  if (!document.execCommand('insertText', false, val)) {
                    el.innerText = val;
                  }
                } catch (e) { el.innerText = val; }
                el.dispatchEvent(new InputEvent('input', {bubbles:true, data:val, inputType:'insertText'}));
              } else if (tag === 'INPUT' || tag === 'TEXTAREA') {
                const proto = tag === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                if (setter) setter.call(el, val); else el.value = val;
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
              } else {
                el.textContent = val;
                el.dispatchEvent(new Event('input', {bubbles:true}));
              }
              if ($submit) {
                const form = el.closest('form');
                const sendBtn = form?.querySelector('button[type="submit"], button[data-testid*="send"], button[aria-label*="Send" i]')
                  || document.querySelector('button[data-testid="send-button"], button[aria-label="Send message" i], button[aria-label="Send prompt" i], button[aria-label*="Send" i]');
                ['keydown','keypress','keyup'].forEach(ev => {
                  el.dispatchEvent(new KeyboardEvent(ev, {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true, cancelable:true}));
                });
                if (sendBtn && !sendBtn.disabled) {
                  sendBtn.click();
                  return 'OK: Typed & clicked Send button.';
                }
                if (form && typeof form.requestSubmit === 'function') {
                  try { form.requestSubmit(); return 'OK: Typed & submitted form.'; } catch(e) {}
                }
                return 'OK: Typed & dispatched Enter key.';
              }
              return 'OK: Typed into [$elementId].';
            })();
        """.trimIndent()
        val out = unquoteJsResult(evalJsRaw(context, js).orEmpty())
        delay(if (submit) 1000L else 250L)
        return out.ifBlank { "Typed into [$elementId]." }
    }

    suspend fun pressKey(context: Context, keyName: String): String {
        val k = keyName.trim().ifBlank { "Enter" }
        val keyCode = when (k.lowercase()) {
            "enter" -> 13
            "tab" -> 9
            "escape", "esc" -> 27
            "backspace" -> 8
            "arrowdown" -> 40
            "arrowup" -> 38
            else -> 13
        }
        val quoted = JSONObject.quote(k)
        val js = """
            (function() {
              const el = document.activeElement || document.body;
              ['keydown','keypress','keyup'].forEach(ev => {
                el.dispatchEvent(new KeyboardEvent(ev, {key:$quoted, code:$quoted, keyCode:$keyCode, which:$keyCode, bubbles:true, cancelable:true}));
              });
              if ($keyCode === 13) {
                const btn = document.querySelector('button[data-testid="send-button"], button[aria-label*="Send" i], button[type="submit"]');
                if (btn && !btn.disabled) btn.click();
              }
              return 'OK: Pressed ' + $quoted;
            })();
        """.trimIndent()
        return unquoteJsResult(evalJsRaw(context, js).orEmpty()).ifBlank { "Pressed $k." }
    }

    suspend fun scroll(context: Context, direction: String): String {
        val dir = direction.trim().lowercase()
        val js = when (dir) {
            "top" -> "window.scrollTo(0, 0); 'OK: Scrolled to top';"
            "bottom" -> "window.scrollTo(0, document.body.scrollHeight); 'OK: Scrolled to bottom';"
            "up" -> "window.scrollBy(0, -Math.round(window.innerHeight * 0.75)); 'OK: Scrolled up';"
            else -> "window.scrollBy(0, Math.round(window.innerHeight * 0.75)); 'OK: Scrolled down';"
        }
        return unquoteJsResult(evalJsRaw(context, js).orEmpty())
    }

    suspend fun evalSafeJs(context: Context, script: String): String {
        val lower = script.lowercase()
        if (lower.contains("document.cookie") || lower.contains("localstorage") || lower.contains("type==='password'") || lower.contains(".password")) {
            return "ERR: Blocked JS accessing cookies, localStorage, or password fields for security."
        }
        setStatus("Running webpage script…")
        val wrapped = "(function(){ try { const r = (function(){ $script })(); return typeof r === 'string' ? r : JSON.stringify(r); } catch(e) { return 'ERR: ' + e.message; } })();"
        return unquoteJsResult(evalJsRaw(context, wrapped).orEmpty()).take(4000)
    }

    suspend fun captureBitmap(context: Context): Bitmap? = withContext(Dispatchers.Main) {
        val wv = webView ?: ensureWebView(context)
        val w = wv.width.takeIf { it > 0 } ?: 1080
        val h = wv.height.takeIf { it > 0 } ?: 1920
        runCatching {
            val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(raw)
            wv.draw(canvas)
            val maxDim = 1280f
            val scale = minOf(1f, maxDim / maxOf(w, h))
            if (scale < 1f) {
                val scaled = Bitmap.createScaledBitmap(raw, (w * scale).toInt(), (h * scale).toInt(), true)
                raw.recycle()
                scaled
            } else {
                raw
            }
        }.getOrNull()
    }

    private suspend fun evalJsRaw(context: Context, script: String): String? {
        val deferred = CompletableDeferred<String?>()
        withContext(Dispatchers.Main) {
            val wv = ensureWebView(context)
            wv.evaluateJavascript(script) { value ->
                deferred.complete(value)
            }
        }
        return withTimeoutOrNull(8_000L) { deferred.await() }
    }

    private fun unquoteJsResult(raw: String): String {
        if (raw.isBlank() || raw == "null") return ""
        return runCatching {
            JSONObject("{\"v\":$raw}").optString("v")
        }.getOrElse {
            raw.trim('"')
        }
    }

    private fun setStatus(text: String) {
        _state.value = _state.value.copy(lastAgentAction = text)
    }

    private val DOM_INDEX_SCRIPT = """
        (function() {
          document.querySelectorAll('[data-alexa-id]').forEach(e => e.removeAttribute('data-alexa-id'));
          const selector = 'a,button,input,textarea,select,[contenteditable="true"],[role="button"],[role="textbox"],[role="link"],[role="tab"],[role="menuitem"],[role="gridcell"],[role="option"]';
          const nodes = Array.from(document.querySelectorAll(selector));
          let id = 0;
          const items = [];
          for (const el of nodes) {
            if (id >= 120) break;
            const r = el.getBoundingClientRect();
            if (r.width < 6 || r.height < 6) continue;
            if (r.bottom < -120 || r.top > window.innerHeight + 400) continue;
            const style = window.getComputedStyle(el);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') continue;
            id++;
            el.setAttribute('data-alexa-id', String(id));
            const isPw = el.type === 'password';
            const tag = el.tagName.toLowerCase();
            const rawText = isPw ? '[PASSWORD]' : (el.innerText || '').trim().replace(/\s+/g, ' ').slice(0, 80);
            const aria = (el.getAttribute('aria-label') || el.getAttribute('title') || '').trim().slice(0, 60);
            const ph = (el.getAttribute('placeholder') || '').trim().slice(0, 60);
            const val = isPw ? '[MASKED]' : (tag === 'input' || tag === 'textarea' || tag === 'select' ? (el.value || '').toString().slice(0, 60) : '');
            const desc = [rawText, aria ? 'aria="' + aria + '"' : '', ph ? 'ph="' + ph + '"' : '', val ? 'val="' + val + '"' : ''].filter(Boolean).join(' ');
            items.push('[' + id + '] <' + tag + (el.isContentEditable ? ' editable' : '') + '> ' + (desc || el.getAttribute('role') || 'item'));
          }
          const bodyText = (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 1800);
          return 'URL: ' + location.href + '\nTITLE: ' + document.title + '\nELEMENTS (' + items.length + '):\n' + items.join('\n') + '\n\nPAGE TEXT:\n' + bodyText;
        })();
    """.trimIndent()
}

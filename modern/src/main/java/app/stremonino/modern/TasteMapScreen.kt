package app.stremonino.modern

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.stremiolite.AccountLibrary
import org.json.JSONArray
import org.json.JSONObject

/**
 * Your taste map: a page (assets/tastemap.html) where you correct each title's shape on the wheel and
 * tap what landed for you. The app gives it your scored titles and does its TMDB and Gemini calls; the
 * map is kept on the account ([app.stremiolite.TasteMap.ID]), so every device and Matches can read it.
 */
object TasteMapPage : Page()

object TasteMapStore {
    fun load(): String = runCatching { JSONObject(AccountLibrary.raw(app.stremiolite.TasteMap.ID) ?: return "{}").optString("name").ifEmpty { "{}" } }.getOrDefault("{}")

    fun save(json: String) {
        val base = AccountLibrary.raw(app.stremiolite.TasteMap.ID)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: app.stremiolite.Sync.newItem(app.stremiolite.TasteMap.ID, "other", "{}")
        AccountLibrary.put(Account.authKey, base.put("name", json).put("removed", true).put("temp", false)
            .put("_mtime", app.stremiolite.Sync.iso(System.currentTimeMillis())))
    }
}

/** What the page can ask the app. Answers to slow questions come back by calling the page's own functions. */
private class TasteBridge(private val web: WebView) {
    private fun reply(fn: String, json: String) = web.post { web.evaluateJavascript("window.$fn && window.$fn(${JSONObject.quote(json)})", null) }

    /** Your scored titles and Your lists, top score first. */
    @JavascriptInterface fun titles(): String {
        val a = JSONArray()
        val seen = HashSet<String>()
        RankModel.all().sortedByDescending { it.score }.forEach { r ->
            if (seen.add(r.id)) a.put(JSONObject().put("id", r.id).put("type", r.type).put("name", r.name).put("year", r.year)
                .put("score", r.score).put("poster", runCatching { Library.poster(r.id) }.getOrDefault("")))
        }
        YourLists.DEFS.forEach { d -> YourLists.of(d.key).forEach { i ->
            if (seen.add(i.id)) a.put(JSONObject().put("id", i.id).put("type", i.type).put("name", i.name).put("year", i.year)
                .put("score", JSONObject.NULL).put("poster", runCatching { Library.poster(i.id) }.getOrDefault("")))
        } }
        return a.toString()
    }

    @JavascriptInterface fun load(): String = TasteMapStore.load()
    @JavascriptInterface fun save(json: String) { runCatching { TasteMapStore.save(json) } }
    @JavascriptInterface fun hasGemini(): Boolean = Shared.text("geminiKey").isNotBlank()

    /** Gemini's shapes for these titles ([{id,type,name,year}]); answered with window.onShapes({id: shape}). */
    @JavascriptInterface fun shapes(json: String) {
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return
        val titles = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .map { app.stremiolite.TasteMap.Title(it.optString("id"), it.optString("type"), it.optString("name"), it.optString("year")) }
        ModernPlatform.async({ app.stremiolite.TasteMap.shapes(Shared.text("geminiKey"), titles) }) { r ->
            val o = JSONObject()
            r.getOrNull()?.forEach { (id, s) -> o.put(id, JSONObject(s)) }
            reply("onShapes", o.toString())
        }
    }

    /** A title search; answered with window.onFound([{id,type,name,year,poster}]). */
    @JavascriptInterface fun search(q: String) {
        val key = Shared.text("tmdbKey")
        ModernPlatform.async({ app.stremiolite.ForYou.search(key, q) }) { r ->
            val a = JSONArray()
            r.getOrNull().orEmpty().forEach { p ->
                a.put(JSONObject().put("id", p.id).put("type", p.type).put("name", p.name).put("year", p.year)
                    .put("score", JSONObject.NULL).put("poster", runCatching { Library.poster(p.id) }.getOrDefault("")))
            }
            reply("onFound", a.toString())
        }
    }

    /** Your score for a title (out of 10), kept with your other scores. */
    @JavascriptInterface fun score(id: String, type: String, name: String, year: String, score: Double) {
        web.post { runCatching { RankModel.score(id, type, name, score, year) } }
    }

    @JavascriptInterface fun close() { web.post { Pages.back() } }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun TasteMapScreen() {
    val ctx = LocalContext.current
    val web = remember {
        WebView(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#0f0d0a"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webChromeClient = WebChromeClient()
            addJavascriptInterface(TasteBridge(this), "App")
            loadUrl("file:///android_asset/tastemap.html")
        }
    }
    DisposableEffect(web) { onDispose { runCatching { web.destroy() } } }
    // Back steps back inside the page first (a title open → the list), then leaves.
    BackHandler {
        web.evaluateJavascript("window.back ? window.back() : false") { r -> if (r != "true") Pages.back() }
    }
    AndroidView({ web }, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding())
}

package es.tarrasquero.iptvandroidtv

import android.app.Activity
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import org.json.JSONTokener
import java.io.File

/**
 * Opens an M3U URL in a normal WebView so the user can complete any site
 * verification themselves. It never solves challenges or exports browser cookies.
 */
class CloudflareCheckActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!(url.startsWith("https://", true) || url.startsWith("http://", true))) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }
        status = TextView(this).apply {
            text = "Abre la lista y completa manualmente la comprobación si aparece."
            textSize = 16f
        }
        root.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    status.text = "Cuando veas el contenido M3U, pulsa «Importar contenido mostrado»."
                }
            }
            loadUrl(url)
        }
        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        val importButton = Button(this).apply {
            text = "Importar contenido mostrado"
            setOnClickListener { capturePlaylist() }
        }
        root.addView(importButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        setContentView(root)
    }

    private fun capturePlaylist() {
        status.text = "Comprobando el contenido de la página..."
        webView.evaluateJavascript("(function(){return document.body ? document.body.innerText : '';})()") { encoded ->
            try {
                val body = JSONTokener(encoded).nextValue() as? String ?: ""
                if (!body.contains("#EXTM3U", ignoreCase = true)) {
                    status.text = "La página todavía no muestra una lista M3U. Completa la comprobación o revisa la dirección."
                    return@evaluateJavascript
                }
                if (body.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
                    status.text = "La lista supera el límite de 12 MiB."
                    return@evaluateJavascript
                }
                val fileName = "verified_playlist_${System.currentTimeMillis()}.m3u"
                File(cacheDir, fileName).writeText(body, Charsets.UTF_8)
                setResult(Activity.RESULT_OK, intent.putExtra(EXTRA_RESULT_FILE, fileName))
                finish()
            } catch (e: Exception) {
                status.text = "No se pudo leer el contenido: ${e.message ?: "error desconocido"}"
            }
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "playlist_url"
        const val EXTRA_RESULT_FILE = "playlist_cache_file"
        private const val MAX_BYTES = 12 * 1024 * 1024
    }
}

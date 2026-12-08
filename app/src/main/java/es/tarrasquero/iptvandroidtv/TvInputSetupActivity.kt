package es.tarrasquero.iptvandroidtv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class TvInputSetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
        }
        layout.addView(TextView(this).apply {
            text = "IPTV Android TV\n\nAñade tus listas y pulsa Actualizar para publicar los canales en Live Channels."
            textSize = 20f
            gravity = Gravity.CENTER
        })
        layout.addView(Button(this).apply {
            text = "Abrir IPTV Android TV"
            setOnClickListener {
                startActivity(Intent(this@TvInputSetupActivity, MainActivity::class.java))
                finish()
            }
        })
        setContentView(layout)
    }
}

package app.zapfile.debug

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.zapfile.ui.design.AppBackground
import app.zapfile.ui.design.GlassSurface
import app.zapfile.ui.design.GlassTone
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.LocalGlassPalette
import app.zapfile.ui.design.GlassPalette
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.pressClickable
import app.zapfile.ui.design.rememberEffects
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.theme.ZapFileTheme

/**
 * DEBUG BUILDS ONLY. A test page for the design system: a scrolling list on the calm background,
 * with a glass bar on top and a glass card at the bottom, and the effect level written on it.
 * Start it with: adb shell am start -n app.zapfile/.debug.GlassDemoActivity [--ez reduce true] [--ez dark true]
 */
class GlassDemoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val reduce = intent.getBooleanExtra("reduce", false)
        val clear = intent.getBooleanExtra("clear", false)
        val forceDark = if (intent.hasExtra("dark")) intent.getBooleanExtra("dark", false) else null
        setContent {
            val effects = rememberEffects(userReduce = reduce)
            ZapFileTheme(darkTheme = forceDark ?: isSystemInDarkTheme(), dynamicColor = false) {
                val base = LocalGlassPalette.current
                // "--ez clear true": almost no tint, to see the blur itself.
                val palette = if (clear) GlassPalette(base.tint.copy(alpha = 0.1f), base.solid, base.edge, base.outline, base.backgroundTop, base.backgroundBottom, base.backgroundGlow) else base
                CompositionLocalProvider(LocalEffects provides effects, LocalGlassPalette provides palette) {
                    val glass = rememberGlassState()
                    AppBackground(Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 140.dp, bottom = 200.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(30) { i ->
                                Card(Modifier.fillMaxWidth().height(72.dp).pressClickable { }) {
                                    Text("Row $i: text behind the glass", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                        GlassSurface(
                            glass,
                            Modifier.statusBarsPadding().padding(16.dp).fillMaxWidth().height(64.dp),
                            shape = Radii.pill, cornerRadius = 32.dp,
                        ) {
                            Text("Glass bar: ${effects.glass} ${effects.reason}", Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleMedium)
                        }
                        GlassSurface(
                            glass,
                            Modifier.align(Alignment.BottomCenter).padding(16.dp).padding(bottom = 32.dp).fillMaxWidth().height(140.dp),
                            tone = GlassTone.Card,
                        ) {
                            Text(
                                "Glass card. Reduce motion: ${effects.reduceMotion}",
                                Modifier.align(Alignment.Center),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

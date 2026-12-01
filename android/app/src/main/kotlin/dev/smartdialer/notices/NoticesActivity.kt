package dev.smartdialer.notices

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.R
import dev.smartdialer.SystemBarIcons
import dev.smartdialer.appGraph
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.theme
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Every library and model the app uses, with the license texts it can show. */
class NoticesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val data = appGraph.realData
        data.start()
        val appearance = data.repositories.settings.appearance.value
        setContent {
            val look by appearance.collectAsState()
            val theme = look.theme()
            SmartDialerTheme(theme) {
                SystemBarIcons(dark = theme.isDark())
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    var shown by rememberSaveable { mutableStateOf<NoticeText?>(null) }
                    BackHandler(enabled = shown != null) { shown = null }
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        val text = shown
                        DialerTopBar(
                            stringResource(text?.title ?: R.string.setup_notices),
                            onBack = { if (shown != null) shown = null else finish() },
                        )
                        if (text == null) Overview { shown = it } else FullText(text)
                    }
                }
            }
        }
    }
}

/** The contents of an asset, read off the main thread; null until then. */
@Composable
private fun asset(path: String): String? {
    val assets = LocalContext.current.assets
    val read by produceState<String?>(null, path) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open(path).bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                ""
            }
        }
    }
    return read
}

@Composable
private fun Overview(open: (NoticeText) -> Unit) {
    val list = asset(LIBRARY_LIST)
    val libraries = list?.let(::parseLibraries).orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(NoticeText.entries) { text ->
            ListRow(
                stringResource(text.title),
                icon = Icons.Rounded.Description,
                onClick = { open(text) },
            )
        }
        item { Heading(stringResource(R.string.notices_models)) }
        items(ModelCatalog.builtIn.models) { model ->
            ListRow(
                model.name,
                supporting = listOf(model.license, model.attribution, model.source).joinToString("\n"),
            )
        }
        item { Heading(stringResource(R.string.notices_libraries)) }
        items(libraries) { library ->
            ListRow(
                library.module,
                supporting = stringResource(R.string.notices_declared, library.license, library.source),
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    ListRow(text, modifier = Modifier.semantics { heading() })
}

@Composable
private fun FullText(text: NoticeText) {
    val whole = asset(text.asset) ?: return
    val shown = if (whole.isEmpty()) listOf(stringResource(R.string.notices_missing)) else pieces(whole)
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            items(shown) { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

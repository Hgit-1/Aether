package com.zhousl.aether.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zhousl.aether.AetherApplication
import com.zhousl.aether.R
import com.zhousl.aether.data.AppLanguage
import com.zhousl.aether.ui.theme.AetherTheme

private const val StartUrl = "com.zhousl.aether.project_web.start_url"
private const val LastUrl = "com.zhousl.aether.project_web.last_url"
private const val ReturnedDraft = "com.zhousl.aether.project_web.draft"
private const val ReturnedScreenshots = "com.zhousl.aether.project_web.screenshots"
private const val MaxProjectWebDraftChars = 10_000
private val DraftHttpLink = Regex("https?://[^\\s<>\\x22\\x60]+", RegexOption.IGNORE_CASE)

internal data class ProjectWebActivityResult(val lastUrl: String, val draft: String?, val screenshots: List<String> = emptyList())

internal fun projectWebActivityIntent(context: Context, url: String): Intent {
    val validated = requireNotNull(verifiedProjectWebUrl(url)) { "Invalid project web address." }
    return Intent(context, IsolatedProjectWebActivity::class.java).putExtra(StartUrl, validated)
}

internal fun projectWebActivityResult(data: Intent?): ProjectWebActivityResult? {
    val lastUrl = data?.getStringExtra(LastUrl)?.let(::verifiedProjectWebUrl) ?: return null
    val draft = data.getStringExtra(ReturnedDraft)?.let(::scrubProjectWebDraft)
    return ProjectWebActivityResult(lastUrl, draft, if (draft == null) emptyList() else
        data.getStringArrayListExtra(ReturnedScreenshots).orEmpty().filter(::validWebSelectionName).take(8))
}

/** Same-UID browser process with a separate WebView directory, not a sandboxed Android UID. */
class IsolatedProjectWebActivity : ComponentActivity() {
    private var lastUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastUrl = savedInstanceState?.getString(LastUrl)?.let(::verifiedProjectWebUrl)
            ?: intent.getStringExtra(StartUrl)?.let(::verifiedProjectWebUrl)
        val initialUrl = lastUrl
        val webReady = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            (application as? AetherApplication)?.isolatedProjectWebReady == true
        val language = when (resources.configuration.locales[0]?.language) {
            "zh" -> AppLanguage.SimplifiedChinese
            "fa" -> AppLanguage.Persian
            "ru" -> AppLanguage.Russian
            else -> AppLanguage.English
        }
        enableEdgeToEdge()
        setContent {
            AetherTheme(language = language) {
                BackHandler { finishBrowser() }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.project_viewer_back))
                            }
                            Text(stringResource(R.string.project_web_process_title),
                                style = MaterialTheme.typography.titleMedium)
                        }
                        if (webReady && initialUrl != null) {
                            ProjectWebBrowser(
                                initialUrl = initialUrl,
                                onUrlChanged = { url -> verifiedProjectWebUrl(url)?.let { lastUrl = it } },
                                onAskPage = { url ->
                                    shareableProjectWebActivityUrl(url)?.let {
                                        finishBrowser(getString(R.string.project_browser_ask_url, it))
                                    }
                                },
                                onAddAnnotationDraft = { draft -> finishBrowser(draft.text, draft.screenshots) },
                                useProcessDataDirectory = true,
                            )
                        } else {
                            Text(
                                stringResource(R.string.project_browser_activity_unavailable),
                                Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        lastUrl?.let { outState.putString(LastUrl, it) }
        super.onSaveInstanceState(outState)
    }

    private fun finishBrowser(draft: String? = null, screenshots: List<String> = emptyList()) {
        val validated = lastUrl?.let(::verifiedProjectWebUrl)
        if (validated != null) {
            setResult(Activity.RESULT_OK, Intent().apply {
                putExtra(LastUrl, validated)
                draft?.let(::scrubProjectWebDraft)?.let {
                    putExtra(ReturnedDraft, it)
                    putStringArrayListExtra(ReturnedScreenshots, ArrayList(screenshots.filter(::validWebSelectionName).take(8)))
                }
            })
        }
        finish()
    }
}

internal fun shareableProjectWebActivityUrl(raw: String): String? =
    verifiedProjectWebUrl(raw)?.substringBefore('#')?.substringBefore('?')

internal fun scrubProjectWebDraft(raw: String): String? {
    val bounded = raw.take(MaxProjectWebDraftChars + 2_048)
        .filterNot { it.isISOControl() && it != '\n' && it != '\t' }
    return DraftHttpLink.replace(bounded) { match ->
        if ('?' in match.value || '#' in match.value) {
            shareableProjectWebActivityUrl(match.value) ?: "…"
        } else match.value
    }.take(MaxProjectWebDraftChars).trim().ifBlank { null }
}

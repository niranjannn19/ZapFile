package app.zapfile.feature.job

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.zapfile.R
import app.zapfile.convert.BatchEntry
import app.zapfile.ui.FileActions
import app.zapfile.ui.failureMessageRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The end of a batch: how many worked, each file, and Save all / Share all / Save as ZIP. */
@Composable
internal fun BatchFinished(entries: List<BatchEntry>, onConvertAnother: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done = entries.filter { it.success }
    var openFailure by remember { mutableStateOf<String?>(null) }

    val saveAll = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            val count = withContext(Dispatchers.IO) { copyAllInto(context, tree, done) }
            Toast.makeText(context, context.getString(R.string.batch_saved_all, count), Toast.LENGTH_SHORT).show()
        }
    }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { target ->
        if (target != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { zipInto(context, target, done) }.isSuccess }
            Toast.makeText(context, if (ok) R.string.batch_saved_zip else R.string.save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    ResultIcon(
        if (done.size == entries.size) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
        tint = if (done.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        celebrate = done.isNotEmpty(),
    )
    JobCard {
    Text(stringResource(R.string.batch_result_title, done.size, entries.size), style = MaterialTheme.typography.headlineSmall)
    if (entries.any { it.failure != null }) {
        Text(stringResource(R.string.batch_failed_files), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }

    if (done.isNotEmpty()) {
        Button(onClick = { saveAll.launch(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Outlined.SaveAlt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.batch_save_all))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { FileActions.shareMany(context, done.map { it.outputUri!!.toUri() }, sharedMime(done)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.batch_share_all), maxLines = 1)
            }
            OutlinedButton(onClick = { saveZip.launch("converted-files.zip") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.FolderZip, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.batch_save_zip), maxLines = 1)
            }
        }
        Text(
            stringResource(R.string.batch_files_in_downloads),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column {
            entries.forEach { entry ->
                val reason = entry.failure
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    leadingContent = {
                        Icon(
                            when {
                                entry.success -> Icons.Outlined.CheckCircle
                                entry.skipped -> Icons.Outlined.DoNotDisturbOn
                                else -> Icons.Outlined.ErrorOutline
                            },
                            contentDescription = null,
                            tint = if (entry.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    },
                    headlineContent = { Text(entry.outputName ?: entry.inputName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        when {
                            entry.skipped -> Text(stringResource(R.string.batch_skipped))
                            reason != null -> Text(
                                if (openFailure == entry.inputName) stringResource(failureMessageRes(reason)) else entry.inputName,
                                maxLines = if (openFailure == entry.inputName) 6 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            else -> Text(entry.inputName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    modifier = Modifier.clickable {
                        when {
                            entry.success -> FileActions.open(context, entry.outputUri!!.toUri(), entry.outputMime ?: "*/*")
                            reason != null -> openFailure = if (openFailure == entry.inputName) null else entry.inputName
                        }
                    },
                )
            }
        }
    }
    TextButton(onClick = onConvertAnother) { Text(stringResource(R.string.convert_another)) }
}

/** One type when all files share it (like image/jpeg), else just the family (like all images), else anything. */
private fun sharedMime(entries: List<BatchEntry>): String {
    val types = entries.mapNotNull { it.outputMime }.distinct()
    if (types.size == 1) return types.single()
    val families = types.map { it.substringBefore('/') }.distinct()
    return if (families.size == 1) "${families.single()}/*" else "*/*"
}

/** Copies every finished file into the folder the person picked. Returns how many were copied. */
private fun copyAllInto(context: Context, tree: Uri, entries: List<BatchEntry>): Int {
    runCatching {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    var count = 0
    for (entry in entries) {
        val name = entry.outputName ?: continue
        val target = runCatching {
            DocumentsContract.createDocument(context.contentResolver, parent, entry.outputMime ?: "application/octet-stream", name)
        }.getOrNull() ?: continue
        val ok = runCatching {
            context.contentResolver.openInputStream(entry.outputUri!!.toUri())!!.use { from ->
                context.contentResolver.openOutputStream(target)!!.use { to -> from.copyTo(to) }
            }
        }.isSuccess
        if (ok) count++
    }
    return count
}

/** Packs every finished file into one ZIP at [target]. */
private fun zipInto(context: Context, target: Uri, entries: List<BatchEntry>) {
    val used = HashSet<String>()
    context.contentResolver.openOutputStream(target)!!.use { out ->
        ZipOutputStream(out.buffered()).use { zip ->
            for (entry in entries) {
                var name = entry.outputName ?: continue
                var n = 2
                while (!used.add(name.lowercase())) name = "${entry.outputName.substringBeforeLast('.')} (${n++}).${entry.outputName.substringAfterLast('.')}"
                zip.putNextEntry(ZipEntry(name))
                context.contentResolver.openInputStream(entry.outputUri!!.toUri())!!.use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}

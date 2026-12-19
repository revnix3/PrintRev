package com.printrev.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.printrev.app.R
import com.printrev.core.pages.PageRange
import com.printrev.core.pages.PageRangeException

/** Largest document the button grid is offered for; longer ones keep the typed range only. */
const val PAGE_PICKER_MAX = 300

/**
 * Pick pages by tapping numbered buttons. Starts from the typed range and writes the shortest range
 * text back ("" = all pages), so the typed field and the buttons always agree.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PagePickerDialog(range: String, pageCount: Int, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember {
        mutableStateOf(try { PageRange.parse(range, pageCount).toSet() } catch (_: PageRangeException) { (0 until pageCount).toSet() })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pick_pages_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = { chosen = (0 until pageCount).toSet() }, label = { Text(stringResource(R.string.subset_all)) })
                    AssistChip(onClick = { chosen = (0 until pageCount step 2).toSet() }, label = { Text(stringResource(R.string.subset_odd)) })
                    AssistChip(onClick = { chosen = (1 until pageCount step 2).toSet() }, label = { Text(stringResource(R.string.subset_even)) })
                    AssistChip(onClick = { chosen = emptySet() }, label = { Text(stringResource(R.string.pick_pages_none)) })
                }
                FlowRow(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (i in 0 until pageCount) {
                        val on = i in chosen
                        val label = (i + 1).toString()
                        val toggle = { chosen = if (on) chosen - i else chosen + i }
                        if (on) FilledTonalButton(onClick = toggle, modifier = Modifier.size(52.dp, 40.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(label) }
                        else OutlinedButton(onClick = toggle, modifier = Modifier.size(52.dp, 40.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(label) }
                    }
                }
                Text(stringResource(R.string.pick_pages_count, chosen.size, pageCount), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(PageRange.format(chosen, pageCount)) }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

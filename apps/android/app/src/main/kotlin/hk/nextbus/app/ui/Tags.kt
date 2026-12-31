// Hashtags: the rider's own labels on the routes they saved.
package hk.nextbus.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import hk.nextbus.app.R
import hk.nextbus.kernel.StopCardRow
import hk.nextbus.kernel.StopCodeSplit
import hk.nextbus.kernel.cleanTag
import hk.nextbus.kernel.tagsInUse
import hk.nextbus.kernel.tagsOf

/** Everything saved, or what one hashtag is on. */
@Composable
fun TagFilter(tags: List<String>, chosen: String?, onChoose: (String?) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
    Arrangement.spacedBy(8.dp),
) {
    Tag(stringResource(R.string.tagEverything), chosen == null) { onChoose(null) }
    tags.forEach { tag -> Tag("#$tag", tag == chosen) { onChoose(tag) } }
}

@Composable
private fun Tag(text: String, on: Boolean, onClick: () -> Unit) =
    FilterChip(on, onClick, { Text(text, style = typography.labelLarge) })

/** The hashtags of one saved route, to turn on and off, and a place to write a new one. */
@Composable
fun TagPicker(tags: List<String>, favourite: String, modifier: Modifier = Modifier, onTag: (String) -> Unit) {
    var writing by rememberSaveable { mutableStateOf(false) }
    val mine = tagsOf(tags, favourite)
    val used = tagsInUse(tags)
    // Three to start from, while the rider has few of their own.
    val ideas = listOf(R.string.tagIdeaHome, R.string.tagIdeaWork, R.string.tagIdeaSchool).map { stringResource(it) }
    // As they stood at first: a hashtag does not move, or go, under the finger that taps it.
    val order = remember { (used + if (used.size < 3) ideas else emptyList()).distinct() }
    if (writing) {
        var typed by rememberSaveable { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val add = {
            // Already on it: saying so again must not take it off.
            val clean = cleanTag(typed)
            if (clean != null && mine.none { it.equals(clean, ignoreCase = true) }) onTag(clean)
            writing = false
        }
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            OutlinedTextField(
                typed,
                { typed = it },
                Modifier.weight(1f).focusRequester(focus),
                label = { Text(stringResource(R.string.tagNew)) },
                prefix = { Text("#") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { add() },
            )
            TextButton(add) { Text(stringResource(R.string.tagAdd)) }
        }
        return
    }
    FlowRow(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        (order + used).distinct().forEach { tag -> Tag("#$tag", tag in mine) { onTag(tag) } }
        Tag("+ ${stringResource(R.string.tagNew)}", false) { writing = true }
    }
}

/** The hashtags of a route held down on Home. */
@Composable
fun TagSheet(row: StopCardRow, stop: StopCodeSplit, tags: List<String>, favourite: String, onTag: (String) -> Unit, onClose: () -> Unit) =
    Sheet(onClose) { _ ->
        Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            RouteChip(row.operator, row.routeNo)
            Column(Modifier.weight(1f)) {
                row.headline?.let { Text(it, style = typography.titleMedium) }
                Text(stop.label, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
            }
        }
        Text(
            stringResource(R.string.tagTitle),
            Modifier.semantics { heading() }.padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 4.dp),
            color = colorScheme.onSurfaceVariant,
            style = typography.labelLarge,
        )
        TagPicker(tags, favourite, Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), onTag)
    }

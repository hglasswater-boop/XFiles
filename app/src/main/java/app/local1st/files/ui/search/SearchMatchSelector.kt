package app.local1st.files.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import app.local1st.files.R
import app.local1st.files.core.search.FilenameMatchMode

@Composable
internal fun SearchMatchSelector(
    mode: FilenameMatchMode,
    onModeChange: (FilenameMatchMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { expanded = true }) {
            Text(stringResource(R.string.search_match_mode, stringResource(mode.labelRes())))
            Text(" ▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FilenameMatchMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(option.labelRes()),
                            fontWeight = if (option == mode) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onModeChange(option)
                    },
                )
            }
        }
    }
}

private fun FilenameMatchMode.labelRes(): Int = when (this) {
    FilenameMatchMode.SUBSTRING -> R.string.search_match_substring
    FilenameMatchMode.PREFIX -> R.string.search_match_prefix
    FilenameMatchMode.SUFFIX -> R.string.search_match_suffix
    FilenameMatchMode.EXACT -> R.string.search_match_exact
}

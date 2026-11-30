package app.local1st.files.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.local1st.files.R

internal enum class FileSelectionAction { COPY, MOVE, DELETE, COMPRESS, SHARE }

@Composable
internal fun FileSelectionActions(
    enabled: Boolean,
    canCompress: Boolean,
    canShare: Boolean,
    compressLabel: String,
    canMove: Boolean = true,
    showDelete: Boolean = true,
    onAction: (FileSelectionAction) -> Unit,
) {
    Row {
        FileActionButton(FileSelectionAction.COPY, stringResource(R.string.copy_to),
            Icons.Outlined.ContentCopy, enabled, onAction)
        FileActionButton(FileSelectionAction.MOVE, stringResource(R.string.move_to),
            Icons.AutoMirrored.Outlined.DriveFileMove, enabled && canMove, onAction)
        if (showDelete) {
            FileActionButton(FileSelectionAction.DELETE, stringResource(R.string.delete),
                Icons.Outlined.Delete, enabled, onAction)
        }
        FileActionButton(FileSelectionAction.COMPRESS, compressLabel,
            Icons.Outlined.Archive, enabled && canCompress, onAction)
        FileActionButton(FileSelectionAction.SHARE,
            stringResource(if (canShare) R.string.share else R.string.share_requires_local_files),
            Icons.Outlined.Share, enabled && canShare, onAction)
    }
}

@Composable
private fun FileActionButton(
    action: FileSelectionAction,
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onAction: (FileSelectionAction) -> Unit,
) {
    TooltipIconButton(
        label = label,
        icon = icon,
        modifier = Modifier.testTag("file-action-${action.name.lowercase()}"),
        enabled = enabled,
        onClick = { onAction(action) },
    )
}

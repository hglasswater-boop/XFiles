package app.local1st.files.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.local1st.files.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FileDetailsLocationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun localLocationCopiesFullPath() {
        assertCopies("/storage/emulated/0/Download/日本語 file.png")
    }

    @Test
    fun smbLocationCopiesFullPath() {
        assertCopies("smb://nas/share/長いフォルダ/さらに長いフォルダ/日本語 file.mp4")
    }

    private fun assertCopies(path: String) {
        lateinit var context: Context
        compose.setContent {
            context = LocalContext.current
            FileDetailsLocationRow(path)
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        compose.runOnIdle {
            clipboard.setPrimaryClip(ClipData.newPlainText("test", "previous"))
        }
        compose.onNodeWithContentDescription(context.getString(R.string.copy_location)).performClick()
        compose.runOnIdle {
            assertEquals(path, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }
}

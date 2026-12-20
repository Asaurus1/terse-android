package com.example.ui.quickadd

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.example.R

/**
 * Exported CREATE_SHORTCUT picker activity so third-party launchers and shortcut
 * panels (e.g., Panels) list Terse's Quick Add shortcut alongside other app shortcuts.
 */
class QuickAddShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val shortcutIntent = Intent(this, QuickAddActivity::class.java).apply {
            action = QuickAddTileService.ACTION_QUICK_ADD
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val iconRes = Intent.ShortcutIconResource.fromContext(this, R.drawable.ic_quick_add_shortcut)

        @Suppress("DEPRECATION")
        val result = Intent().apply {
            putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent)
            putExtra(Intent.EXTRA_SHORTCUT_NAME, getString(R.string.shortcut_quick_add_short))
            putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE, iconRes)
        }

        setResult(Activity.RESULT_OK, result)
        finish()
    }
}

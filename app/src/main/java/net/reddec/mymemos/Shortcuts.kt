package net.reddec.mymemos

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * Launcher shortcuts for the tags this device writes most: long-press the icon and the composer
 * already holds `#tag`. Rebuilt only when the list changes, so there is no cache to invalidate.
 */
object Shortcuts {

    const val ACTION_NEW_TAGGED = "net.reddec.mymemos.NEW_TAGGED"
    const val EXTRA_TAG = "tag"
    private const val LIMIT = 4

    fun publish(context: Context, tags: List<String>) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        // The static "New memo" is one of the slots the launcher advertises, so it gives way.
        val room = (manager.maxShortcutCountPerActivity - 1).coerceAtLeast(1)
        val shortcuts = tags.take(minOf(LIMIT, room)).map { tag ->
            ShortcutInfo.Builder(context, "tag-$tag")
                .setShortLabel("#${tag.take(10)}")
                .setLongLabel("New memo #$tag")
                .setIcon(Icon.createWithResource(context, R.drawable.ic_mdi_light_tag))
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(ACTION_NEW_TAGGED)
                        .putExtra(EXTRA_TAG, tag),
                )
                .build()
        }
        // A launcher may refuse to persist shortcuts (locked profile, rate limit); the app works
        // without them, so this is not worth failing anything over.
        runCatching { manager.setDynamicShortcuts(shortcuts) }
    }
}

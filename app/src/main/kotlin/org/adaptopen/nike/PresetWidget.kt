package org.adaptopen.nike

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Widget con i 3 preset, applicati a entrambe le scarpe. Il tocco apre NAO, che applica il preset. */
class PresetWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        const val EXTRA_SLOT = "preset_slot"

        fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val views = RemoteViews(context.packageName, R.layout.widget_presets)
            listOf(R.id.p1, R.id.p2, R.id.p3).forEachIndexed { slot, id ->
                val i = Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_SLOT, slot)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                views.setOnClickPendingIntent(
                    id,
                    PendingIntent.getActivity(context, slot, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                )
            }
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }
}

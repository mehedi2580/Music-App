package com.music.app.core.appwidgets

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.music.app.core.appwidgets.config.WidgetConfigStore
import com.music.app.core.appwidgets.widget.CardWidget
import com.music.app.core.appwidgets.widget.CircleWidget
import com.music.app.core.appwidgets.widget.CookieWidget
import com.music.app.core.appwidgets.widget.GridWidget
import com.music.app.core.appwidgets.widget.LibraryWidget

/** Refresh ony any change so Widgets dont go stale */
abstract class MusicWidgetReceiver : GlanceAppWidgetReceiver() {

    final override val glanceAppWidget get() = widgetFor(this)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        // The data itself is fetched inside the Glance session
        WidgetUpdater.notifyWidgetsChanged(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetConfigStore.clear(context, appWidgetIds)
    }
}

class CardWidgetReceiver : MusicWidgetReceiver()

class CircleWidgetReceiver : MusicWidgetReceiver()

class CookieWidgetReceiver : MusicWidgetReceiver()

class GridWidgetReceiver : MusicWidgetReceiver()

class LibraryWidgetReceiver : MusicWidgetReceiver()

internal val widgetsByReceiver: Map<String, MusicWidget> = mapOf(
    CardWidgetReceiver::class.java.name to CardWidget(),
    CircleWidgetReceiver::class.java.name to CircleWidget(),
    CookieWidgetReceiver::class.java.name to CookieWidget(),
    GridWidgetReceiver::class.java.name to GridWidget(),
    LibraryWidgetReceiver::class.java.name to LibraryWidget()
)

internal fun widgetFor(receiver: MusicWidgetReceiver): GlanceAppWidget =
    widgetsByReceiver.getValue(receiver.javaClass.name)

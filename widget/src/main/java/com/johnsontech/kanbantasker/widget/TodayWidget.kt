@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle

class TodayWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val store = WidgetStateStore(context)
        val initial = store.read()
        val updates = store.observe()
        provideContent {
            val state by updates.collectAsState(initial)
            WidgetContent(context, state)
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        context.sendBroadcast(TodayWidgetActions.refreshIntent(context))
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        context.sendBroadcast(TodayWidgetActions.refreshIntent(context))
    }
}

@Composable
private fun WidgetContent(
    context: Context,
    state: WidgetState,
) {
    val size = todayWidgetSize(LocalSize.current.height.value, context.resources.configuration.fontScale)
    val presentation = state.toPresentation(size)
    Column(
        GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFFF8F9FF), Color(0xFF111318)))
            .padding(16.dp),
    ) {
        Text(
            "Kanban Tasker - Today",
            maxLines = 1,
            modifier =
                GlanceModifier.clickable(
                    actionStartActivity(TodayWidgetActions.openTodayIntent(context)),
                ),
            style =
                TextStyle(
                    color = ColorProvider(Color(0xFF1A1B20), Color(0xFFE3E2E9)),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                ),
        )
        presentation.summaryLines.forEachIndexed { index, line ->
            Text(
                line,
                maxLines = 1,
                modifier = GlanceModifier.padding(top = if (index == 0) 8.dp else 4.dp),
                style = TextStyle(color = ColorProvider(Color(0xFF45464F), Color(0xFFC7C5D0))),
            )
        }
        LazyColumn(GlanceModifier.defaultWeight().fillMaxWidth()) {
            items(presentation.tasks) { task -> WidgetTaskRow(context, task) }
            if (presentation.hiddenTaskCount > 0) {
                item {
                    Text(
                        "+${presentation.hiddenTaskCount} more",
                        modifier = GlanceModifier.padding(top = 4.dp),
                        style =
                            TextStyle(
                                fontWeight = FontWeight.Medium,
                                color = ColorProvider(Color(0xFF45464F), Color(0xFFC7C5D0)),
                            ),
                    )
                }
            }
        }
        WidgetActions(context, presentation)
    }
}

@Composable
private fun WidgetTaskRow(
    context: Context,
    task: TodayWidgetTaskPresentation,
) {
    Column(
        GlanceModifier
            .fillMaxWidth()
            .padding(top = 8.dp, start = 8.dp, end = 8.dp, bottom = 4.dp)
            .clickable(actionStartActivity(TodayWidgetActions.openTaskIntent(context, task.summary.identity))),
    ) {
        Text(
            text = task.summary.title,
            maxLines = 1,
            style = TextStyle(fontWeight = FontWeight.Medium, color = ColorProvider(Color(0xFF1A1B20), Color(0xFFE3E2E9))),
        )
        if (task.detail.isNotBlank()) {
            Text(
                text = task.detail,
                maxLines = 1,
                style = TextStyle(fontSize = 12.sp, color = ColorProvider(Color(0xFF5C5D66), Color(0xFFC7C5D0))),
            )
        }
    }
}

@Composable
private fun WidgetActions(
    context: Context,
    presentation: TodayWidgetPresentation,
) {
    Row(GlanceModifier.padding(top = 10.dp)) {
        ActionText(
            label = presentation.openLabel,
            modifier =
                GlanceModifier.clickable(
                    actionStartActivity(TodayWidgetActions.openTodayIntent(context)),
                ),
        )
        presentation.refreshLabel?.let { label ->
            ActionText(
                label = label,
                modifier =
                    GlanceModifier.padding(start = 20.dp).clickable(
                        actionSendBroadcast(TodayWidgetActions.refreshIntent(context)),
                    ),
            )
        }
    }
}

@Composable
private fun ActionText(
    label: String,
    modifier: GlanceModifier,
) {
    Box(modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
        Text(
            text = label,
            maxLines = 1,
            style =
                TextStyle(
                    color = ColorProvider(Color(0xFF2856A6), Color(0xFFADC6FF)),
                    fontWeight = FontWeight.Medium,
                ),
        )
    }
}

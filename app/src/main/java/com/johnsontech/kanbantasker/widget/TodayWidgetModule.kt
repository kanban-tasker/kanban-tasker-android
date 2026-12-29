package com.johnsontech.kanbantasker.widget

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TodayWidgetModule {
    @Binds
    @Singleton
    abstract fun widgetStateWriter(store: WidgetStateStore): WidgetStateWriter

    @Binds
    @Singleton
    abstract fun widgetUpdater(updater: GlanceTodayWidgetUpdater): TodayWidgetUpdater

    @Binds
    @Singleton
    abstract fun widgetScheduler(scheduler: WorkManagerTodayWidgetScheduler): TodayWidgetScheduler
}

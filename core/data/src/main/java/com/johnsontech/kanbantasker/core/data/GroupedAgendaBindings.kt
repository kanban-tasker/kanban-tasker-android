package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class GroupedAgendaBindings {
    @Binds
    @Singleton
    abstract fun schedulePages(implementation: DefaultSchedulePageRepository): SchedulePageRepository

    @Binds
    @Singleton
    abstract fun calendarPages(implementation: DefaultCalendarPageRepository): CalendarPageRepository

    @Binds
    @Singleton
    abstract fun groupedAgenda(implementation: DefaultGroupedAgendaRepository): GroupedAgendaRepository

    @Binds
    @Singleton
    abstract fun todayPages(implementation: DefaultTodayPageRepository): TodayPageRepository
}

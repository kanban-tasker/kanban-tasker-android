package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.QueryMap

/** Cohesive additive agenda transport, inherited by the authenticated Kanban service. */
interface AgendaPagingApiService {
    @GET("api/v1/agenda/calendar/days")
    suspend fun calendarDays(
        @QueryMap query: Map<String, String>,
    ): CalendarDaysSummaryWire

    @GET("api/v1/agenda/calendar/days/{date}/tasks")
    suspend fun calendarDayTasks(
        @Path("date") date: String,
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<KanbanTask>

    @GET("api/v1/agenda/today/summary")
    suspend fun todaySummary(
        @QueryMap query: Map<String, String>,
    ): TodaySummaryWire

    @GET("api/v1/agenda/{section}/tasks")
    suspend fun agendaTasksPage(
        @Path("section") section: String,
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<KanbanTask>

    @GET("api/v1/agenda/boards")
    suspend fun agendaBoardsPage(
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<AgendaBoardOptionWire>

    @GET("api/v1/agenda/my-plate/view")
    suspend fun groupedAgendaView(
        @QueryMap query: Map<String, String>,
    ): GroupedAgendaViewWire

    @GET("api/v1/agenda/my-plate/group-tasks")
    suspend fun groupedAgendaTasks(
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<KanbanTask>

    @GET("api/v1/agenda/my-plate/summary")
    suspend fun groupedAgendaSummary(
        @QueryMap query: Map<String, String>,
    ): GroupedAgendaSummaryWire

    @GET("api/v1/agenda/my-plate/groups")
    suspend fun groupedAgendaGroups(
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<AgendaGroupWire>
}

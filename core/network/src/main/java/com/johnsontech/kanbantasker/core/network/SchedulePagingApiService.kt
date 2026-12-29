package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.json.JsonElement
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.QueryMap

interface SchedulePagingApiService {
    @GET("api/v1/agenda/schedule/projections/{projectionId}/days/{date}/occurrences")
    suspend fun scheduleDayPage(
        @Path("projectionId") projectionId: String,
        @Path("date") date: String,
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<ScheduleOccurrenceWire>

    @GET("api/v1/agenda/schedule/projections/{projectionId}/days")
    suspend fun scheduleDays(
        @Path("projectionId") projectionId: String,
        @QueryMap query: Map<String, String>,
    ): ScheduleDaysSummaryWire

    @GET("api/v1/agenda/schedule")
    suspend fun schedulePage(
        @QueryMap query: Map<String, String>,
    ): Response<JsonElement>

    @GET("api/v1/agenda/schedule/projections/{projectionId}")
    suspend fun scheduleProjection(
        @Path("projectionId") projectionId: String,
    ): SchedulePreparationWire

    @GET("api/v1/agenda/schedule/projections/{projectionId}/facets/{kind}")
    suspend fun scheduleFacets(
        @Path("projectionId") projectionId: String,
        @Path("kind") kind: String,
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<ScheduleFacetWire>
}

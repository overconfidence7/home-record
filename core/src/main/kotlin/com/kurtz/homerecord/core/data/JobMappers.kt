package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Job
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

fun JobEntity.toJob(): Job = Job(
    id = id, name = name, clientId = clientId, homeId = homeId, address = address, lat = lat, lng = lng, status = status,
    startDate = startDate, endDate = endDate, budgetHours = budgetHours, phases = decodePhases(phasesJson), notes = notes,
    deleted = deletedAt != null,
)

fun List<JobEntity>.toJobs(): List<Job> = map { it.toJob() }

/** A row whose phases column is unreadable shows no phases rather than failing the screen. */
private fun decodePhases(json: String): List<String> =
    runCatching { Json.decodeFromString(ListSerializer(String.serializer()), json) }.getOrDefault(emptyList())

package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Job

fun JobEntity.toJob(): Job = Job(
    id = id, name = name, clientId = clientId, homeId = homeId, address = address, lat = lat, lng = lng, status = status,
    startDate = startDate, endDate = endDate, budgetHours = budgetHours, notes = notes, deleted = deletedAt != null,
)

fun List<JobEntity>.toJobs(): List<Job> = map { it.toJob() }

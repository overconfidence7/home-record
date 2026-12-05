package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Client

fun ClientEntity.toClient(): Client = Client(id, name, phone, email, address, deleted = deletedAt != null)

fun List<ClientEntity>.toClients(): List<Client> = map { it.toClient() }

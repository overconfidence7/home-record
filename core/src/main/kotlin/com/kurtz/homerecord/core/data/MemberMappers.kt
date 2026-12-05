package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Member

fun MemberEntity.toMember(): Member = Member(id, name, role, deleted = deletedAt != null)

fun List<MemberEntity>.toMembers(): List<Member> = map { it.toMember() }

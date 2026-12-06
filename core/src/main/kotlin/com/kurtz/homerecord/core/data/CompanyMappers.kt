package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Company

fun CompanyEntity.toCompany(): Company = Company(id, name, phone, email, logoPath)

package com.kurtz.homerecord.core.photo

/** Whether a photo's or file's bytes are on this phone after asking for them, and why not when they aren't. */
enum class OnPhone { Ready, NoNetwork, NotUploaded, Failed }

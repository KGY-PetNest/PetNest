package ru.hukm.petnest.plugins.statuspages

class ConflictException(override val message: String, val code: String? = null) : RuntimeException(message)

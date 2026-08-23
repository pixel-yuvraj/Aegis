package com.aegis.app

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
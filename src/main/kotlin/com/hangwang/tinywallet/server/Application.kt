package com.hangwang.tinywallet.server

import com.hangwang.tinywallet.server.plugins.configureHTTP
import com.hangwang.tinywallet.server.plugins.configureMonitoring
import com.hangwang.tinywallet.server.plugins.configureRouting
import com.hangwang.tinywallet.server.plugins.configureSerialization
import io.ktor.server.application.Application

fun Application.module() {
    configureSerialization()
    configureMonitoring()
    configureHTTP()
    configureRouting()
}

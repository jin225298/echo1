package com.signinput.bff.plugins

import com.signinput.bff.routes.asrRoute
import com.signinput.bff.routes.optimizeRoute
import com.signinput.bff.routes.userRoute
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import java.time.Duration

fun Application.configureRouting() {
    install(WebSockets) {
        pingPeriod = Duration.ofSeconds(30)
        maxFrameSize = 65536L
        masking = false
    }

    routing {
        route("/api/v1") {
            get("/health") {
                call.respondText("{\"status\":\"ok\"}", ContentType.Application.Json)
            }
            optimizeRoute()
            asrRoute()
            userRoute()
        }
    }
}

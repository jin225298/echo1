package com.signinput.bff.routes

import com.signinput.bff.InvalidParamException
import com.signinput.bff.model.MultiOptimizeRequest
import com.signinput.bff.model.OptimizeRequest
import com.signinput.bff.model.OptimizeResponse
import com.signinput.bff.plugins.JWT_AUTH
import com.signinput.bff.plugins.getUserId
import com.signinput.bff.service.OptimizeService
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.koin.ktor.ext.inject

fun Route.optimizeRoute() {
    val optimizeService: OptimizeService by inject()

    authenticate(JWT_AUTH) {
        post("/optimize") {
            val request = try {
                call.receive<OptimizeRequest>()
            } catch (e: Exception) {
                throw InvalidParamException("请求体格式错误：${e.message}")
            }

            if (request.text.isBlank()) {
                throw InvalidParamException("text 不能为空")
            }
            if (request.text.length > 500) {
                throw InvalidParamException("text 长度不能超过 500 字符")
            }

            val userId = call.getUserId()
            val response: OptimizeResponse = optimizeService.optimize(
                userId  = userId,
                text    = request.text,
                mode    = request.mode,
                context = request.context
            )

            call.respond(response)
        }

        post("/optimize/multi") {
            val request = try {
                call.receive<MultiOptimizeRequest>()
            } catch (e: Exception) {
                throw InvalidParamException("请求体格式错误：${e.message}")
            }

            if (request.text.isBlank()) {
                throw InvalidParamException("text 不能为空")
            }
            if (request.text.length > 500) {
                throw InvalidParamException("text 长度不能超过 500 字符")
            }

            val userId = call.getUserId()
            val response = optimizeService.optimizeMulti(
                userId  = userId,
                text    = request.text,
                mode    = request.mode,
                context = request.context
            )

            call.respond(response)
        }
    }
}

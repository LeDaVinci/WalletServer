package com.hangwang.tinywallet.server.asset

import com.hangwang.tinywallet.server.model.ApiException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.assetRoutes(service: AssetCatalogService) {
    get("/assets/native") {
        val chainId = call.request.queryParameters["chainId"]?.toLongOrNull()
            ?: throw ApiException(HttpStatusCode.BadRequest, "INVALID_ASSET_QUERY", "chainId is required")
        val currency = call.request.queryParameters["currency"] ?: "usd"
        val response = try {
            service.nativeAsset(chainId, currency)
        } catch (exception: IllegalArgumentException) {
            throw ApiException(HttpStatusCode.BadRequest, "INVALID_ASSET_QUERY", exception.message.orEmpty())
        }
        call.respond(response)
    }
}

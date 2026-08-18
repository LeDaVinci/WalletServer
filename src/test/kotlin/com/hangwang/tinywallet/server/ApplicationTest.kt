package com.hangwang.tinywallet.server

import com.hangwang.tinywallet.server.model.ApiError
import com.hangwang.tinywallet.server.model.HealthResponse
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class ApplicationTest {
    @Test
    fun `health endpoint returns service status`() = testApplication {
        application { module() }
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }

        val response = client.get("/api/v1/health")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            HealthResponse(
                status = "ok",
                service = "tinywallet-server",
                version = "0.1.0",
                environment = "local",
            ),
            response.body(),
        )
    }

    @Test
    fun `unknown route returns structured error`() = testApplication {
        application { module() }
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }

        val response = client.get("/missing")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(
            ApiError(
                code = "NOT_FOUND",
                message = "Resource not found",
            ),
            response.body(),
        )
    }
}

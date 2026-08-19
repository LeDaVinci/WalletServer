package com.hangwang.tinywallet.server.rpc

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

@Serializable
data class EthereumRpcRequest(
    val jsonrpc: String,
    val method: String,
    val params: JsonArray = JsonArray(emptyList()),
    val id: JsonElement,
)

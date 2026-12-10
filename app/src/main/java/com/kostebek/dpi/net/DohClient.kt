package com.kostebek.dpi.net

import android.net.Network
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class DohClient(private val networkProvider: () -> Network?) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .callTimeout(2500, TimeUnit.MILLISECONDS)
        .socketFactory(PhysicalNetworkSocketFactory(networkProvider))
        .build()

    fun resolve(query: ByteArray, providerUrl: String): ByteArray? {
        return runCatching {
            val body = query.toRequestBody(DNS_MESSAGE_MEDIA_TYPE)
            val request = Request.Builder()
                .url(providerUrl)
                .post(body)
                .header("Accept", "application/dns-message")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return null
                }
                response.body?.bytes()?.takeIf { it.size >= 12 }
            }
        }.getOrNull()
    }

    fun resetConnections() {
        client.connectionPool.evictAll()
    }

    private class PhysicalNetworkSocketFactory(
        private val networkProvider: () -> Network?
    ) : SocketFactory() {

        private fun delegate(): SocketFactory {
            return networkProvider()?.socketFactory ?: getDefault()
        }

        override fun createSocket(): Socket = delegate().createSocket()

        override fun createSocket(host: String?, port: Int): Socket =
            delegate().createSocket(host, port)

        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int
        ): Socket = delegate().createSocket(host, port, localHost, localPort)

        override fun createSocket(host: InetAddress?, port: Int): Socket =
            delegate().createSocket(host, port)

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket = delegate().createSocket(address, port, localAddress, localPort)
    }

    companion object {
        private val DNS_MESSAGE_MEDIA_TYPE = "application/dns-message".toMediaType()
    }
}

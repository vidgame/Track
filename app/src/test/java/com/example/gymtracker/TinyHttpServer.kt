package com.example.gymtracker

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URI
import kotlin.concurrent.thread

/**
 * Serveur HTTP/1.1 minimal pour les tests JVM.
 *
 * `com.sun.net.httpserver` n'est pas visible à la compilation des tests unitaires Android
 * (le classpath est android.jar) : ce serveur n'utilise que `java.net`.
 * Une requête par connexion, réponse avec `Connection: close`.
 */
internal class TinyHttpServer(private val handler: (Request) -> Pair<Int, String>) : AutoCloseable {
    class Request(val method: String, val uri: URI, val headers: Map<String, String>, val body: ByteArray) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort

    private val acceptor = thread(isDaemon = true, name = "tiny-http") {
        while (!socket.isClosed) {
            val client = try { socket.accept() } catch (_: SocketException) { break }
            client.use { connection ->
                val input = BufferedInputStream(connection.getInputStream())
                val requestLine = input.readLine() ?: return@use
                val (method, target) = requestLine.split(' ').let { it[0] to it[1] }
                val headers = buildMap {
                    while (true) {
                        val line = input.readLine().orEmpty()
                        if (line.isEmpty()) break
                        put(line.substringBefore(':').trim().lowercase(), line.substringAfter(':').trim())
                    }
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                val body = ByteArray(length).also { buffer ->
                    var read = 0
                    while (read < length) {
                        val n = input.read(buffer, read, length - read)
                        if (n < 0) break
                        read += n
                    }
                }
                val (code, response) = handler(Request(method, URI(target), headers, body))
                val bytes = response.toByteArray(Charsets.UTF_8)
                val output = connection.getOutputStream()
                output.write(
                    ("HTTP/1.1 $code X\r\nContent-Type: application/json\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                )
                output.write(bytes)
                output.flush()
            }
        }
    }

    override fun close() {
        socket.close()
        acceptor.join(2_000)
    }

    private fun InputStream.readLine(): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = read()
            if (b < 0) return if (line.size() == 0) null else line.toString(Charsets.ISO_8859_1.name())
            if (b == '\n'.code) return line.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
            line.write(b)
        }
    }
}

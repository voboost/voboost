package ru.voboost.cluster

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class ClusterTransportTest {
    @get:Rule val temporary = TemporaryFolder(File("build/cluster-test-tmp").apply { mkdirs() })

    @Test fun pairedTlsRelaysExactBytesAndRejectsForeignCertificate() =
        runBlocking {
            val serverIdentity = identity("server")
            val clientIdentity = identity("client")
            val serverPin = pin(serverIdentity)
            val clientPin = pin(clientIdentity)
            val emptyPasswordIdentity =
                KeyStore.getInstance("PKCS12").apply {
                    load(null, charArrayOf())
                    val alias = clientIdentity.aliases().nextElement()
                    setKeyEntry(
                        alias,
                        clientIdentity.getKey(alias, "fixture-password".toCharArray()),
                        charArrayOf(),
                        clientIdentity.getCertificateChain(alias),
                    )
                }
            val credential =
                ByteArrayOutputStream().also {
                    emptyPasswordIdentity.store(it, charArrayOf())
                }.toByteArray()
            val context = serverContext(serverIdentity, clientPin)
            val host = "127.0.0.1"
            val loopback = InetAddress.getByName(host)

            fun listener() = ServerSocket(0, 1, loopback).apply { soTimeout = 3_000 }

            fun ServerSocket.serve(block: (SSLSocket) -> Unit) {
                accept().use { raw ->
                    // Give the provider the numeric peer explicitly. Conscrypt 2.5.2 otherwise
                    // reflects on InetAddress.holder() during client authentication on JDK 17.
                    val socket =
                        context.socketFactory.createSocket(
                            raw,
                            raw.inetAddress.hostAddress,
                            raw.port,
                            false,
                        ) as SSLSocket
                    socket.use {
                        it.useClientMode = false
                        it.needClientAuth = true
                        it.soTimeout = 2_000
                        block(it)
                    }
                }
            }

            val server = listener()
            val captured = AtomicReference<Pair<ByteArray, ByteArray>>()
            val failure = AtomicReference<Throwable>()

            fun awaitPeer(
                peer: Thread,
                delivery: Result<ByteArray>,
            ) {
                peer.join(5_000)
                assertTrue("TLS peer did not finish", !peer.isAlive)
                failure.get()?.let { error ->
                    delivery.exceptionOrNull()?.let(error::addSuppressed)
                    throw error
                }
            }

            val receipt = byteArrayOf(11, 12, 13)
            val thread =
                Thread {
                    try {
                        server.serve { socket ->
                            val input = DataInputStream(socket.inputStream)
                            val header = ByteArray(input.readInt())
                            input.readFully(header)
                            val bodies = ByteArray(5)
                            input.readFully(bodies)
                            captured.set(header to bodies)
                            val output = DataOutputStream(socket.outputStream)
                            output.writeInt(receipt.size)
                            output.write(receipt)
                            output.flush()
                            // The client waits for receipt EOF before closing its side.
                            // Read through EOF to catch even delayed trailing bytes.
                            socket.shutdownOutput()
                            assertEquals("Trailing bytes after file bodies", -1, input.read())
                        }
                    } catch (error: Throwable) {
                        failure.set(error)
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            val config =
                ClusterTransportConfig(
                    host,
                    server.localPort,
                    serverPin,
                    clientPin,
                    credential.size.toLong(),
                    clusterSha256(credential),
                )
            testLease(credential, config).use { lease ->
                val result = server.use { runCatching { PinnedClusterTransport().deliver(lease) } }
                awaitPeer(thread, result)
                assertArrayEquals(receipt, result.getOrThrow())
                assertArrayEquals(
                    ClusterContracts.networkHeader(
                        lease.files.map {
                            it.metadata
                        },
                    ),
                    captured.get().first,
                )
                assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), captured.get().second)
            }

            val foreign = listener()
            val hostile =
                Thread {
                    try {
                        foreign.serve { socket ->
                            // Even the first application byte must be unavailable.
                            val abort =
                                assertThrows(IOException::class.java) { socket.inputStream.read() }
                            // The pin failure can close TCP before the peer receives a TLS alert.
                            when (generateSequence<Throwable>(abort) { it.cause }.last()) {
                                is SocketException, is EOFException, is SSLException -> Unit
                                else -> throw abort
                            }
                        }
                    } catch (error: Throwable) {
                        failure.set(error)
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            testLease(
                credential,
                config.copy(port = foreign.localPort, serverCertificateSha256 = "0".repeat(64)),
            ).use {
                    lease ->
                val result = foreign.use { runCatching { PinnedClusterTransport().deliver(lease) } }
                awaitPeer(hostile, result)
                val rejected = result.exceptionOrNull() ?: error("Foreign certificate accepted")
                val cause = generateSequence(rejected) { it.cause }.last()
                if (cause !is IllegalArgumentException ||
                    cause.message != "Cluster server certificate pin differs"
                ) {
                    throw rejected
                }
            }
            val rejected =
                assertThrows(IllegalArgumentException::class.java) {
                    PinnedClusterTransport().tlsContext(
                        credential,
                        config.copy(clientCertificateSha256 = "0".repeat(64)),
                    )
                }
            assertEquals("Cluster client certificate pin differs", rejected.message)
            credential.fill(0)
        }

    @Test fun cancellationClosesAStalledHandshake() =
        runBlocking {
            val client = identity("cancel-client")
            val empty =
                KeyStore.getInstance("PKCS12").apply {
                    load(null, charArrayOf())
                    val alias = client.aliases().nextElement()
                    setKeyEntry(
                        alias,
                        client.getKey(alias, "fixture-password".toCharArray()),
                        charArrayOf(),
                        client.getCertificateChain(alias),
                    )
                }
            val credential =
                ByteArrayOutputStream().also {
                    empty.store(
                        it,
                        charArrayOf(),
                    )
                }.toByteArray()
            val server = java.net.ServerSocket(0)
            val closed = java.util.concurrent.CountDownLatch(1)
            val peer =
                Thread {
                    try {
                        server.accept().use { socket ->
                            socket.soTimeout = 3_000
                            val input = socket.inputStream
                            while (input.read() >= 0) { }
                            closed.countDown()
                        }
                    } catch (_: Exception) {
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            val config =
                ClusterTransportConfig(
                    "127.0.0.1",
                    server.localPort,
                    "0".repeat(64),
                    pin(client),
                    credential.size.toLong(),
                    clusterSha256(credential),
                )
            val started = System.nanoTime()
            testLease(credential, config).use { lease ->
                val failure =
                    runCatching {
                        kotlinx.coroutines.withTimeout(
                            150,
                        ) { PinnedClusterTransport().deliver(lease) }
                    }.exceptionOrNull()
                assertTrue(
                    "Cancellation became ${failure?.javaClass?.name}: ${failure?.message}",
                    failure is kotlinx.coroutines.TimeoutCancellationException,
                )
            }
            assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
            assertTrue(closed.await(2, java.util.concurrent.TimeUnit.SECONDS))
            server.close()
            peer.join(2_000)
            credential.fill(0)
        }

    private fun identity(name: String): KeyStore {
        val path = File(temporary.root, "$name.p12")
        val executable = File(System.getProperty("java.home"), "bin/keytool").absolutePath
        val process =
            ProcessBuilder(
                executable,
                "-genkeypair",
                "-alias",
                name,
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-validity",
                "2",
                "-dname",
                "CN=$name",
                "-keystore",
                path.path,
                "-storetype",
                "PKCS12",
                "-storepass",
                "fixture-password",
                "-keypass",
                "fixture-password",
            ).redirectErrorStream(
                true,
            ).start()
        process.inputStream.use { it.readBytes() }
        assertTrue(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(0, process.exitValue())
        return KeyStore.getInstance("PKCS12").apply {
            path.inputStream().use { load(it, "fixture-password".toCharArray()) }
        }
    }

    private fun pin(store: KeyStore): String =
        clusterSha256(
            store.getCertificate(store.aliases().nextElement()).encoded,
        )

    private fun serverContext(
        store: KeyStore,
        clientPin: String,
    ): SSLContext {
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        manager.init(store, "fixture-password".toCharArray())
        val trust =
            object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

                override fun checkClientTrusted(
                    chain: Array<out X509Certificate>,
                    authType: String,
                ) {
                    require(clusterSha256(chain.first().encoded) == clientPin)
                }

                override fun checkServerTrusted(
                    chain: Array<out X509Certificate>,
                    authType: String,
                ) = error("Server-only fixture")
            }
        return SSLContext.getInstance("TLS").apply {
            init(manager.keyManagers, arrayOf<TrustManager>(trust), SecureRandom())
        }
    }
}

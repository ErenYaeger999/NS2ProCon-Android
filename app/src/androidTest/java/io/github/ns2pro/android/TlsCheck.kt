package io.github.ns2pro.android

import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.net.ssl.*

/** Exercise the real provider and Android Keystore without requiring a system pairing code. */
object TlsCheck {
    @JvmStatic fun verify() {
        LocalClient()
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "ns2pro-wireless-tls-v2"
        val cert = keystore.getCertificate(alias) as X509Certificate
        val key = keystore.getKey(alias,null) as PrivateKey
        val trusted = KeyStore.getInstance("BKS").apply { load(null); setCertificateEntry("only",cert) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }
        val km = object : X509ExtendedKeyManager() {
            override fun getCertificateChain(a: String?) = arrayOf(cert)
            override fun getPrivateKey(a: String?) = key
            override fun chooseServerAlias(t: String?,p: Array<out Principal>?,s: Socket?) = alias.takeIf { t=="RSA" }
            override fun chooseClientAlias(t: Array<out String>?,p: Array<out Principal>?,s: Socket?) = alias
            override fun getClientAliases(t: String?,p: Array<out Principal>?) = arrayOf(alias)
            override fun getServerAliases(t: String?,p: Array<out Principal>?) = arrayOf(alias)
        }
        val ssl = SSLContext.getInstance("TLSv1.3",org.conscrypt.OpenSSLProvider())
        ssl.init(arrayOf(km),trust.trustManagers,null)
        val local = InetAddress.getByName("127.0.0.1")
        (ssl.serverSocketFactory.createServerSocket(0,1,local) as SSLServerSocket).use { server ->
            server.enabledProtocols = arrayOf("TLSv1.3")
            server.needClientAuth = true
            server.soTimeout = 4000
            val task = FutureTask {
                (server.accept() as SSLSocket).use { peer ->
                    peer.soTimeout = 4000
                    peer.startHandshake()
                    check(peer.session.peerCertificates.single() == cert)
                }
            }
            Thread(task,"test-tls").start()
            (ssl.socketFactory.createSocket(local,server.localPort) as SSLSocket).use { client ->
                client.enabledProtocols = arrayOf("TLSv1.3")
                client.soTimeout = 4000
                client.startHandshake()
                check(client.session.peerCertificates.single() == cert)
                task.get(5,TimeUnit.SECONDS)
            }
        }
    }
}

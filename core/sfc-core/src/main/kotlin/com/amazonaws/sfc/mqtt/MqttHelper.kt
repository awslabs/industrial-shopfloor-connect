package com.amazonaws.sfc.mqtt

import com.amazonaws.sfc.crypto.CertificateHelper
import com.amazonaws.sfc.crypto.KeyHelpers
import com.amazonaws.sfc.log.Logger
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttClientPersistence
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.security.KeyStore
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.*

class MqttHelper(private val mqttConnectionConfig: MqttConnectionOptions, private val logger: Logger) {

    private val className = this::class.java.name

    private val trustManagerFactory: TrustManagerFactory by lazy {

        val log = logger.getCtxLoggers(className, "trustManagerFactory")

        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null)

        val sslServerCertificate = sslServerCert

        log.trace("Server SSL certificate is $sslServerCertificate")

        sslServerCertificate.forEachIndexed { i, c ->
            keyStore.setCertificateEntry("server_cert_$i", c)
        }

        if (mqttConnectionConfig.protocol == MqttConnectionProtocol.SSL && mqttConnectionConfig.rootCA != null) {
            log.info("Loading CA certificate from ${mqttConnectionConfig.rootCA?.absolutePath}")
            val certificateFactory = CertificateFactory.getInstance("X.509")
            val caCerts = certificateFactory.generateCertificates(mqttConnectionConfig.rootCA!!.inputStream())
            caCerts.forEachIndexed { i, c ->
                keyStore.setCertificateEntry("ca_cert_$i", c)
                log.trace("Loaded CA certificate is $c")
            }
        }

        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagerFactory.init(keyStore)

        trustManagerFactory
    }

    private val keyManagerFactory: KeyManagerFactory by lazy {

        val log = logger.getCtxLoggers(className, "keyManagerFactory")

        val certificateFactory = CertificateFactory.getInstance("X.509")

        log.info("Loading certificates from certificate file ${mqttConnectionConfig.certificate?.absolutePath} ")
        val certificateChain = certificateFactory.generateCertificates(mqttConnectionConfig.certificate?.inputStream())
        certificateChain.forEach { c ->
            log.trace("Loaded certificate is $c")
        }

        log.trace("Loading private key from ${mqttConnectionConfig.privateKey?.absolutePath}")
        val privateKey = mqttConnectionConfig.privateKey?.let { KeyHelpers.loadPrivateKey(it) }
        log.trace("Loaded private key is ${privateKey.toString()}")

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null)
        keyStore.setKeyEntry("private_key", privateKey, null, certificateChain.toTypedArray<Certificate>())
        val keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagerFactory.init(keyStore, null)

        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagerFactory.init(keyStore)
        keyManagerFactory
    }

    private fun connectionOptions(cleanSession: Boolean, keepAliveInterval: Int): MqttConnectOptions {

        val sslContext = sslContext

        val options = MqttConnectOptions()

        if (sslContext != null) {
            options.socketFactory = sslContext.socketFactory
        }
        options.keepAliveInterval = keepAliveInterval
        options.isAutomaticReconnect = true
        options.isCleanSession = cleanSession
        options.connectionTimeout = mqttConnectionConfig.connectTimeout.inWholeSeconds.toInt()
        options.isHttpsHostnameVerificationEnabled = mqttConnectionConfig.verifyHostname

        if (mqttConnectionConfig.password != null) {
            options.password = mqttConnectionConfig.password!!.toCharArray()
        }

        if (mqttConnectionConfig.username != null) {
            options.userName = mqttConnectionConfig.username
        }
        return options
    }

    private val sslContext: SSLContext? by lazy {
        if (mqttConnectionConfig.protocol == MqttConnectionProtocol.SSL) {
            val sslContext = SSLContext.getInstance("TLSv1.3")
            sslContext.init(keyManagerFactory.keyManagers, trustManagerFactory.trustManagers, null)
            sslContext
        } else null
    }


    private val sslServerCert: MutableList<X509Certificate> by lazy {

        val log = logger.getCtxLoggers(className, "sslServerCert")

        // use certificate from certificate file if configured
        if (mqttConnectionConfig.sslServerCert != null) {
            log.info("Loading server certificate from file ${mqttConnectionConfig.sslServerCert!!.absolutePath}")
            CertificateHelper.loadX509Certificates(mqttConnectionConfig.sslServerCert!!).toMutableList()
        }

        log.info("Loading server certificate from  ${mqttConnectionConfig.endPoint}:${mqttConnectionConfig.port}")
        val serverCertificates: MutableList<X509Certificate> = mutableListOf()
        val sslContext = SSLContext.getInstance("TLS")

        // setup ssl context
        sslContext.init(null, arrayOf<TrustManager>(object : X509TrustManager {

            override fun checkClientTrusted(x509Certificates: Array<X509Certificate>, s: String) {
                serverCertificates.add(x509Certificates[0])
            }

            override fun checkServerTrusted(x509Certificates: Array<X509Certificate>, s: String) {
                serverCertificates.add(x509Certificates[0])
            }

            override fun getAcceptedIssuers(): Array<X509Certificate?> {
                return arrayOfNulls(0)
            }
        }), null)

        // request certificates over socket connection
        (sslContext.socketFactory.createSocket(mqttConnectionConfig.address, mqttConnectionConfig.port ?: 443) as SSLSocket).use { sslSocket ->
            sslSocket.useClientMode = true
            sslSocket.startHandshake()
            serverCertificates
        }
        serverCertificates
    }

    /**
     * Builds a client and connects it with a clean session and a keep alive interval of
     * [DEFAULT_KEEP_ALIVE_INTERVAL] seconds.
     * @param clientID String Client ID to connect with
     * @param persistence MqttClientPersistence Persistence for the client
     * @return MqttClient The connected client
     */
    fun buildClient(clientID: String, persistence: MqttClientPersistence = MemoryPersistence()): MqttClient =
        buildClient(clientID, persistence, cleanSession = true, keepAliveInterval = DEFAULT_KEEP_ALIVE_INTERVAL)

    /**
     * Builds a client and connects it.
     * @param clientID String Client ID to connect with
     * @param persistence MqttClientPersistence Persistence for the client
     * @param cleanSession Boolean False keeps the session: the broker holds, under the client ID, the subscriptions
     * of the client and the QoS 1 and 2 messages that are published for them while the client is away
     * @param keepAliveInterval Int Keep alive interval in seconds, 0 for none
     * @param callback Makes the callback of the client. It is set before the client connects, so it also gets the
     * messages a broker sends as soon as the connection is made, as it does with what it kept for a session
     * @return MqttClient The connected client
     */
    fun buildClient(
        clientID: String,
        persistence: MqttClientPersistence,
        cleanSession: Boolean,
        keepAliveInterval: Int,
        callback: ((MqttClient) -> org.eclipse.paho.client.mqttv3.MqttCallback)? = null
    ): MqttClient {

        val log = logger.getCtxLoggers(className, "mqttClient")

        try {
            log.trace("Building mqtt client")
            val options = connectionOptions(cleanSession, keepAliveInterval)
            val client = MqttClient(mqttConnectionConfig.endPoint, clientID, persistence)
            if (callback != null) {
                client.setCallback(callback(client))
            }
            log.trace("Connecting to ${mqttConnectionConfig.endPoint}:${mqttConnectionConfig.port}")
            client.connect(options)
            return client
        } catch (e: Exception) {
            logger.getCtxErrorLog(className, "client")("Error building MQTT client, $e")
            throw e
        }
    }

    companion object {
        const val DEFAULT_KEEP_ALIVE_INTERVAL = 300
    }

}
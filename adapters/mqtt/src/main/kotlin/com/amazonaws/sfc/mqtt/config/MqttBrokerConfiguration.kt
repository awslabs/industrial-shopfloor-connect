
// Copyright Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0


package com.amazonaws.sfc.mqtt.config

import com.amazonaws.sfc.config.ConfigurationClass
import com.amazonaws.sfc.config.ConfigurationException
import com.amazonaws.sfc.config.Validate
import com.amazonaws.sfc.mqtt.MqttConnectionOptions
import com.amazonaws.sfc.mqtt.MqttHelper
import com.google.gson.annotations.SerializedName
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

@ConfigurationClass
class MqttBrokerConfiguration : MqttConnectionOptions(), Validate {



    @SerializedName(CONFIG_WAIT_AFTER_CONNECT_ERROR)
    private var _waitAfterConnectError = DEFAULT_WAIT_AFTER_CONNECT_ERROR
    val waitAfterConnectError: Duration
        get() = _waitAfterConnectError.toDuration(DurationUnit.SECONDS)

    @SerializedName(CONFIG_MQTT_CLIENT_ID)
    private var _clientId: String? = null

    /**
     * Client ID the source connects with. Without one a new ID is generated for every connection.
     */
    val clientId: String?
        get() = _clientId?.trim()?.ifEmpty { null }

    @SerializedName(CONFIG_CLEAN_SESSION)
    private var _cleanSession: Boolean = true

    /**
     * False keeps the session: the broker holds the subscriptions of the client ID and the QoS 1 messages that are
     * published for them while the source is not connected.
     */
    val cleanSession: Boolean
        get() = _cleanSession

    @SerializedName(CONFIG_KEEP_ALIVE)
    private var _keepAlive: Int = MqttHelper.DEFAULT_KEEP_ALIVE_INTERVAL

    /**
     * Keep alive interval in seconds, 0 for none
     */
    val keepAlive: Int
        get() = _keepAlive


    @Throws(ConfigurationException::class)
    override fun validate() {
        if (validated) return
        super.validate()
        validateConnectionTimeout()
        validateWaitAfterConnectError()
        validateSession()
        validateKeepAlive()
        validated = true
    }

    private fun atLeastOneSecond(t: Duration) = t >= (1.toDuration(DurationUnit.SECONDS))


    private fun validateWaitAfterConnectError() =
        ConfigurationException.check(
            atLeastOneSecond(waitAfterConnectError),
            "Wait after connect error $CONFIG_WAIT_AFTER_CONNECT_ERROR must be 1 second or longer",
            "WaitAfterConnectError",
            this
        )

    // The broker keeps a session under its client ID, so a session can only be kept for an ID that stays the same
    private fun validateSession() =
        ConfigurationException.check(
            cleanSession || clientId != null,
            "$CONFIG_CLEAN_SESSION can only be false if $CONFIG_MQTT_CLIENT_ID is set",
            CONFIG_CLEAN_SESSION,
            this
        )

    private fun validateKeepAlive() =
        ConfigurationException.check(
            keepAlive >= 0,
            "$CONFIG_KEEP_ALIVE must be 0 or a number of seconds",
            CONFIG_KEEP_ALIVE,
            this
        )

    private fun validateConnectionTimeout() =
        ConfigurationException.check(
            atLeastOneSecond(connectTimeout),
            "Connect timeout $CONFIG_MQTT_CONNECT_TIMEOUT must be 1 second or longer",
            CONFIG_MQTT_CONNECT_TIMEOUT,
            this
        )


    companion object {
        const val DEFAULT_WAIT_AFTER_CONNECT_ERROR = 60
        private const val CONFIG_WAIT_AFTER_CONNECT_ERROR = "WaitAfterConnectError"
        const val CONFIG_CLEAN_SESSION = "CleanSession"
        const val CONFIG_KEEP_ALIVE = "KeepAlive"

        private val default = MqttBrokerConfiguration()

        fun create(
            endpoint: String = default._endPoint,
            port: Int? = default._port,
            username: String? = default._username,
            password: String? = default._password,
            certificate: String? = default._certificate,
            privateKey: String? = default._privateKey,
            rootCA: String? = default._rootCA,
            sslServerCert: String? = default._sslServerCert,
            connectTimeout: Int = default._connectTimeout,
            waitAfterConnectError: Int = default._waitAfterConnectError,
            clientId: String? = default._clientId,
            cleanSession: Boolean = default._cleanSession,
            keepAlive: Int = default._keepAlive,
        ): MqttConnectionOptions {


            val instance = MqttBrokerConfiguration()
            with(instance) {
                _endPoint = endpoint
                _port = port
                _username = username
                _password = password
                _certificate = certificate
                _privateKey = privateKey
                _rootCA = rootCA
                _sslServerCert = sslServerCert
                _connectTimeout = connectTimeout
                _waitAfterConnectError= waitAfterConnectError
                _clientId = clientId
                _cleanSession = cleanSession
                _keepAlive = keepAlive
            }
            return instance
        }


    }
}
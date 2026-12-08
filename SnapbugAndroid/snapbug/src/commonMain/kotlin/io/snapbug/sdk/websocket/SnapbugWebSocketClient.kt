package io.snapbug.sdk.websocket

internal expect fun buildSnapbugWebSocketClient() : SnapbugWebSocketClient

interface SnapbugWebSocketClient {

    @Throws(Throwable::class)
    suspend fun connect(
        address: String,
        port: Int,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    )

    /**
     * Connect using a full WebSocket URL (e.g. relay URL).
     * Default implementation throws — platforms that support relay must override.
     */
    suspend fun connectUrl(
        url: String,
        onMessageReceived: (String) -> Unit,
        onClosed: () -> Unit,
    ) {
        throw UnsupportedOperationException("connectUrl not supported on this platform")
    }

    suspend fun sendPendingMessages()

    suspend fun sendMessage(message: String): Boolean

    /**
     * Текстовый кадр только в живой сокет — без отката в офлайн-очередь. Через него идёт
     * [io.snapbug.sdk.core.SnapbugMessageSender.sendImmediate] (`packageOffer`/`packageEnd`
     * пакета `.snapbug`) и заголовок файла, отправляемого через relay: кадр, повторённый из
     * очереди после переподключения, пришёл бы без своего продолжения (бинарных кадров или
     * ждущего ответа отправителя). `true` — только если кадр отдан подключённому сокету.
     */
    suspend fun sendMessageImmediate(message: String): Boolean = sendMessage(message)

    /**
     * Send a binary frame over the WebSocket (used for relay file uploads).
     * Returns true if sent successfully.
     */
    suspend fun sendBinaryMessage(data: ByteArray): Boolean = false

    /**
     * Сколько байт уже передано сокету, но ещё не ушло в сеть. По нему отправитель
     * бинарных кадров пакета ждёт, пока очередь не опустится ниже порога. 0 — платформа
     * не отдаёт размер очереди (давление там обеспечивает сама подвешенная отправка).
     * Реализации по умолчанию нет: каждая платформа задаёт значение явно.
     */
    fun queuedBytes(): Long

    /**
     * Отправляет бинарный кадр пакета `.snapbug` только в живой сокет — мимо офлайн-очереди.
     * false — сокета нет или он отказал в отправке. Реализации по умолчанию нет: молчаливый
     * `false` незаметно выключил бы доставку пакетов на платформе, забывшей его реализовать.
     */
    suspend fun sendBinaryFrame(bytes: ByteArray): Boolean

    suspend fun disconnect()
}


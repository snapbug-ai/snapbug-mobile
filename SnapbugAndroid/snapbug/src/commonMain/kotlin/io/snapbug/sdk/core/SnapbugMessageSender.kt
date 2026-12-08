package io.snapbug.sdk.core

interface SnapbugMessageSender {

   suspend fun send(
        plugin: String,
        method: String,
        body: String,
    )

    /**
     * Отправка мимо офлайн-очереди: если транспорт не может доставить сообщение прямо сейчас,
     * бросает исключение, а не откладывает его до переподключения. Так уходят сообщения, которые
     * имеют смысл только вживую: `packageOffer`/`packageEnd` передачи пакета `.snapbug` (оффер,
     * повторённый из очереди после переподключения, начал бы передачу, которую уже никто не
     * ведёт) и сохранённые краши (они удаляются с диска только после настоящей отправки).
     */
    suspend fun sendImmediate(
        plugin: String,
        method: String,
        body: String,
    ) = send(plugin, method, body)

    suspend fun sendPendingMessages()

}
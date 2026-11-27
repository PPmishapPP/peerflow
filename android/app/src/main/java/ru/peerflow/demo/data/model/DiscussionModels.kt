package ru.peerflow.demo.data.model

/**
 * Метка «по делу» на сообщении или предложении (`BR-REL-1`).
 *
 * Два состояния взаимоисключающие: у человека ровно одна метка на объект, и
 * повторное нажатие меняет её вид, а не добавляет вторую. Согласие или
 * несогласие с аргументом меткой не выражается — для этого есть ответ.
 *
 * @property label подпись кнопки на экране
 * @property server строковое имя метки в API
 */
enum class RelevanceMark(val label: String, val server: String) {
    UP("по делу", "UP"),
    DOWN("не по делу", "DOWN");

    companion object {

        /**
         * Разбирает метку из ответа сервера.
         *
         * @param value строковое имя метки; `null` — метки нет
         * @return метка или `null`
         */
        fun fromServer(value: String?): RelevanceMark? =
            value?.let { name -> entries.firstOrNull { it.server == name } }
    }
}

/**
 * Варианты сортировки сообщений (`BR-DISC-5`, `BR-DISC-7`).
 *
 * Значение [query] уходит на сервер: правило «по делу» одно на всех, и клиент
 * его не пересчитывает.
 *
 * @property query значение параметра `sort` в запросе
 * @property label подпись переключателя на экране
 */
enum class MessageSort(val query: String, val label: String) {
    RELEVANT("relevant", "По делу"),
    NEW("new", "Новые"),
}

/**
 * Сообщение дискуссии глазами экрана (`BR-DISC-1`–`BR-DISC-3`).
 *
 * [replies] приходят с сервера вложенными и уже в нужном порядке: клиент
 * дерево не сортирует и не перестраивает (`BR-DISC-6`).
 *
 * @property relevance значимость: «вверх» минус «вниз» (`BR-REL-2`)
 * @property waitingForReview ждёт ли оценки: меток нет и окно не истекло
 *                             (`BR-REL-3`); по нему рисуется заголовок блока
 * @property myMark метка текущего человека; `null` — не оценивал
 * @property canMark можно ли ставить метку: своё сообщение оценивать нельзя
 *                   (`BR-REL-1`)
 */
data class DiscussionMessage(
    val id: String,
    val authorId: String,
    val authorName: String,
    val body: String,
    val createdAt: String,
    val up: Long = 0,
    val down: Long = 0,
    val relevance: Long = 0,
    val waitingForReview: Boolean = false,
    val myMark: RelevanceMark? = null,
    val canMark: Boolean = true,
    val replies: List<DiscussionMessage> = emptyList(),
) {
    /** Есть ли ответы: для отступов ветки на экране. */
    val hasReplies: Boolean get() = replies.isNotEmpty()
}

/**
 * Ветка обсуждения целиком (`BR-DISC-1`–`BR-DISC-7`).
 *
 * Скрытых сообщений больше нет: метка «вниз» опускает аргумент в порядке, но
 * не прячет его (`BR-REL-1`), поэтому в ответе нет ни счётчика скрытых, ни
 * плашки «N скрыто».
 */
data class DiscussionThread(
    val messages: List<DiscussionMessage> = emptyList(),
) {
    val isEmpty: Boolean get() = messages.isEmpty()

    /** Есть ли что показать: пустота ветки — это тоже сообщение для человека. */
    val hasContent: Boolean get() = messages.isNotEmpty()
}

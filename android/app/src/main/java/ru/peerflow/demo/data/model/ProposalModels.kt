package ru.peerflow.demo.data.model

/**
 * Варианты сортировки списка предложений (`BR-RANK-4`).
 *
 * Значение [query] уходит на сервер: порядок считает он, а не клиент. Иначе
 * правило значимости разъехалось бы между платформами (`BR-REL-2`).
 */
enum class ProposalSort(val query: String, val label: String) {
    RELEVANT("relevant", "По делу"),
    BUDGET("budget", "По бюджету"),
    NEW("new", "Новые"),
}

/**
 * Стадия предложения (`BR-LIFE-1`…`BR-LIFE-10`).
 *
 * Сервер присылает строку; неизвестную стадию не скрываем и не угадываем —
 * показываем как есть, чтобы новый статус на сервере не ломал список.
 */
enum class ProposalStage(val label: String) {
    DISCUSSION("На обсуждении"),
    IN_WORK("В работе"),
    CLOSED("Закрыто"),
    REJECTED("Не делаем");

    companion object {

        /**
         * Разбирает стадию из ответа сервера.
         *
         * @param value строковое имя стадии
         * @return стадия; для незнакомого значения — [DISCUSSION], чтобы
         *         предложение не пропало из списка
         */
        fun fromServer(value: String): ProposalStage =
            entries.firstOrNull { it.name == value } ?: DISCUSSION
    }
}

/** Голос текущего пользователя по предложению (`BR-VOTE-13`). */
data class MyVote(val inFavor: Boolean)

/**
 * Предложение глазами клиента.
 *
 * Посчитанные сервером числа ([participants], [relevance]) не пересчитываются
 * здесь: правило сообщества (`BR-REL-2`, `BR-RANK-6`), и дублировать его на
 * клиенте значило бы однажды получить два разных ответа.
 *
 * [participants] — справка о том, сколько людей причастно к задаче. На порядок
 * она не влияет: поднимают предложение только метки «по делу».
 *
 * [budget] — потолок, утверждённый сообществом (`BR-BUDGET-2`); [taskBudget] —
 * цена действующего лидера (`BR-LIFE-6`), пока лидера нет — `null`.
 */
data class ProposalSummary(
    val id: String,
    val title: String,
    val description: String,
    val authorId: String,
    val authorName: String,
    val budget: Long,
    val taskBudget: Long? = null,
    val stage: ProposalStage,
    val votesFor: Long,
    val votesAgainst: Long,
    val participants: Long,
    val up: Long = 0,
    val down: Long = 0,
    val relevance: Long = 0,
    val waitingForReview: Boolean = false,
    val myMark: RelevanceMark? = null,
    val canMark: Boolean = true,
    val createdAt: String,
    val decidedAt: String? = null,
    val votingDeadline: String? = null,
    val votingClosed: Boolean,
    val votingStatus: String,
    val myVote: MyVote? = null,
) {
    /** Голосование ещё идёт — можно голосовать или менять голос. */
    val canVote: Boolean get() = stage == ProposalStage.DISCUSSION && !votingClosed

    /** Текущий человек уже проголосовал. */
    val votedByMe: Boolean get() = myVote != null
}

/**
 * Список предложений двумя секциями (`BR-RANK-5`).
 *
 * Секции приходят с сервера готовыми: их состав — правило сообщества, а не
 * оформление экрана. Внутри секции порядок тоже задан сервером, поэтому клиент
 * не пересортировывает и не склеивает блок «Ждёт оценки» сам (`BR-REL-3`).
 */
data class ProposalSections(
    val inWork: List<ProposalSummary> = emptyList(),
    val discussing: List<ProposalSummary> = emptyList(),
) {
    val isEmpty: Boolean get() = inWork.isEmpty() && discussing.isEmpty()

    /** Находит предложение в любой секции. */
    fun byId(id: String): ProposalSummary? =
        inWork.firstOrNull { it.id == id } ?: discussing.firstOrNull { it.id == id }
}

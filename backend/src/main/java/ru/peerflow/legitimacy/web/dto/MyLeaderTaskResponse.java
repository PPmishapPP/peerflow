package ru.peerflow.legitimacy.web.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Задача, по которой у человека действует мандат лидера
 * ({@code BR-LEADER-12}).
 *
 * <p>Отличается от строки передачи доверия ({@link DelegationResponse}) тем,
 * что отвечает на другой вопрос: не «кому я доверяю», а «где я сейчас лидер и
 * насколько прочна моя позиция». Поэтому здесь есть своя легитимность и бюджет,
 * а получателя доверия нет.
 *
 * <p>Легитимность — число членов, передавших доверие лидеру прямо сейчас
 * ({@code BR-LEGIT-4}). Она показывается, потому что именно она объясняет
 * {@code BR-LEADER-9} и {@code BR-LEADER-10}: мандат кончается, когда лидера
 * обошли или поддержка иссякла. Человек должен видеть это раньше, чем мандат
 * закончится, а не узнавать из отказа.
 *
 * <p>Стадия приходит подписью ({@code BR-WEB-5}), как и в передачах доверия:
 * клиент не сводит перечисления сам.
 *
 * @param taskId      задача
 * @param proposalId  предложение, из которого она создана
 * @param title       тема предложения — название задачи
 * @param stage       подпись стадии задачи
 * @param closureOpen идёт ли голосование «выполнено / не выполнено»
 *                    ({@code BR-LIFE-8})
 * @param support     сколько членов поддерживают лидера сейчас
 *                    ({@code BR-LEGIT-4})
 * @param taskBudget  бюджет задачи — цена лидера ({@code BR-BUDGET-3});
 *                    {@code null}, если лидера нет
 * @param startedAt   когда мандат выдан ({@code BR-LEADER-3})
 */
public record MyLeaderTaskResponse(
        UUID taskId,
        UUID proposalId,
        String title,
        String stage,
        boolean closureOpen,
        long support,
        Long taskBudget,
        Instant startedAt
) {
}

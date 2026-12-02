package ru.peerflow.subtask.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.task.domain.Task;

/**
 * Порядок дерева подзадач ({@code BR-SUB-8}).
 *
 * <p>Клиент рисует присланный список как есть, поэтому «родитель раньше
 * ребёнка» и «внутри уровня — по времени создания» должны быть свойством
 * ответа, а не пожеланием. Проверяем обход отдельно от базы: здесь нет ни
 * задачи, ни прав, только форма дерева.
 */
class SubtaskTreeTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final Community community = Community.create("Маяк");

    private final User author = member("anna", "Анна");

    private final Task task = task();

    @Test
    @DisplayName("Родитель идёт раньше детей, глубина растёт (BR-SUB-8)")
    void ordersParentBeforeChildren() {
        Subtask root = subtask("Корень", null, NOW);
        Subtask child = subtask("Ребёнок", root, NOW.plusSeconds(60));
        Subtask grandchild = subtask("Внук", child, NOW.plusSeconds(120));

        List<SubtaskTree.Node> ordered =
                SubtaskTree.order(List.of(grandchild, child, root));

        assertThat(ordered).extracting(node -> node.subtask().getTitle())
                .containsExactly("Корень", "Ребёнок", "Внук");
        assertThat(ordered).extracting(SubtaskTree.Node::depth)
                .containsExactly(0, 1, 2);
    }

    @Test
    @DisplayName("Внутри уровня порядок по времени создания (BR-SUB-8)")
    void ordersSiblingsByCreation() {
        Subtask second = subtask("Вторая", null, NOW.plusSeconds(60));
        Subtask first = subtask("Первая", null, NOW);
        Subtask firstChild = subtask("Ребёнок первой", first, NOW.plusSeconds(120));

        List<SubtaskTree.Node> ordered =
                SubtaskTree.order(List.of(second, firstChild, first));

        assertThat(ordered).extracting(node -> node.subtask().getTitle())
                .containsExactly("Первая", "Ребёнок первой", "Вторая");
        assertThat(ordered).extracting(SubtaskTree.Node::depth)
                .containsExactly(0, 1, 0);
    }

    @Test
    @DisplayName("Сирота поднимается наверх, а не пропадает (BR-SUB-8)")
    void orphanGoesToTopLevel() {
        Subtask missingParent = subtask("Потерянный", null, NOW);
        // Родитель не попал в выборку: строку всё равно показываем, иначе
        // история работы исчезала бы молча.
        Subtask orphan = subtask("Сирота", subtask("Чужой родитель", null, NOW), NOW);
        ReflectionTestUtils.setField(orphan.getParent(), "id", UUID.randomUUID());

        List<SubtaskTree.Node> ordered = SubtaskTree.order(List.of(orphan, missingParent));

        assertThat(ordered).extracting(node -> node.subtask().getTitle())
                .contains("Сирота");
        assertThat(ordered).filteredOn(node -> node.subtask().getTitle().equals("Сирота"))
                .singleElement()
                .satisfies(node -> assertThat(node.depth()).isZero());
    }

    @Test
    @DisplayName("Пустой набор даёт пустое дерево, а не ошибку (BR-SUB-8)")
    void emptyListIsEmptyTree() {
        assertThat(SubtaskTree.order(List.of())).isEmpty();
    }

    private Subtask subtask(String title, Subtask parent, Instant createdAt) {
        Subtask subtask = Subtask.create(task, parent, title, "Описание", null, createdAt);
        // Идентификатор в жизни выдаёт база; тесту формы дерева он нужен,
        // чтобы отличить строки друг от друга.
        ReflectionTestUtils.setField(subtask, "id", UUID.randomUUID());
        return subtask;
    }

    private Task task() {
        Proposal proposal = Proposal.create(author, community, "Дверь", "Описание", 4500L, NOW);
        proposal.accept(NOW);
        return Task.create(proposal, NOW);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}

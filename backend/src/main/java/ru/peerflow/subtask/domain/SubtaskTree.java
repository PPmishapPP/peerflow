package ru.peerflow.subtask.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Дерево подзадач плоским списком с глубиной ({@code BR-SUB-8}).
 *
 * <p>Клиенту нужно раскрывать и сворачивать уровни и рисовать отступы.
 * Вложенные {@code children} заставили бы его либо обходить дерево, либо
 * пересобирать индексы; плоский список в порядке обхода даёт и порядок, и
 * глубину, и естественно ложится в {@code <ul>} с отступом по {@code depth}.
 *
 * <p>Порядок: родитель раньше ребёнка, внутри уровня — по времени создания.
 * Сирота (родитель не попал в выборку) поднимается на верхний уровень, а не
 * пропадает: история работы не должна исчезать молча.
 */
public final class SubtaskTree {

    private SubtaskTree() {
    }

    /**
     * Упорядочивает подзадачи в порядке обхода и считает глубину.
     *
     * @param subtasks подзадачи задачи в любом порядке
     * @return плоский список «подзадача — глубина»
     */
    public static List<Node> order(List<Subtask> subtasks) {
        Map<UUID, List<Subtask>> children = new LinkedHashMap<>();
        Map<UUID, Subtask> known = new HashMap<>();
        for (Subtask subtask : subtasks) {
            known.put(subtask.getId(), subtask);
        }

        List<Subtask> roots = new ArrayList<>();
        for (Subtask subtask : subtasks) {
            Subtask parent = subtask.getParent();
            if (parent == null || !known.containsKey(parent.getId())) {
                roots.add(subtask);
            } else {
                children.computeIfAbsent(parent.getId(), id -> new ArrayList<>())
                        .add(subtask);
            }
        }

        Comparator<Subtask> byCreated =
                Comparator.comparing(Subtask::getCreatedAt).thenComparing(Subtask::getId);
        roots.sort(byCreated);
        children.values().forEach(list -> list.sort(byCreated));

        List<Node> ordered = new ArrayList<>(subtasks.size());
        for (Subtask root : roots) {
            append(ordered, root, 0, children);
        }
        return ordered;
    }

    private static void append(List<Node> ordered, Subtask subtask, int depth,
                               Map<UUID, List<Subtask>> children) {
        ordered.add(new Node(subtask, depth));
        for (Subtask child : children.getOrDefault(subtask.getId(), List.of())) {
            append(ordered, child, depth + 1, children);
        }
    }

    /**
     * Узел дерева: подзадача и её глубина.
     *
     * @param subtask подзадача
     * @param depth   глубина; {@code 0} — верхний уровень
     */
    public record Node(Subtask subtask, int depth) {
    }
}

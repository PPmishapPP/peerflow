package ru.peerflow.proposal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Разбор якорей описания ({@code BR-FORMAT-3}, {@code BR-POLL-2},
 * {@code design.md}, решения 2 и 3).
 *
 * <p>Проверяются те четыре случая, из-за которых якорь становится обманом:
 * указал на несуществующую запись, прислал запись без якоря, вставил один
 * токен дважды и написал испорченный токен. Все они должны отказывать до
 * сохранения — иначе читатель увидит пустое место, а автор не узнает об этом.
 */
class DescriptionAnchorsTest {

    private static final UUID FIRST = UUID.fromString("8f14e45f-ceea-467a-9a3c-1b2c3d4e5f60");
    private static final UUID SECOND = UUID.fromString("3c59dc04-8e5f-4b1e-9f1a-2b3c4d5e6f71");

    @Test
    @DisplayName("Обычный текст без якорей — пустые списки (BR-FORMAT-1)")
    void plainTextHasNoAnchors() {
        DescriptionAnchors anchors = DescriptionAnchors.parse("Просто абзац текста");

        assertThat(anchors.imageIds()).isEmpty();
        assertThat(anchors.pollKeys()).isEmpty();
    }

    @Test
    @DisplayName("Якоря читаются в порядке появления (BR-POLL-2)")
    void anchorsKeepTextOrder() {
        String text = """
                ## Раздел

                [[poll:coffee]]
                [[image:%s]]
                [[poll:owner]]
                """.formatted(FIRST);

        DescriptionAnchors anchors = DescriptionAnchors.parse(text);

        assertThat(anchors.pollKeys()).containsExactly("coffee", "owner");
        assertThat(anchors.imageIds()).containsExactly(FIRST);
    }

    @Test
    @DisplayName("Якорь и запись должны совпадать (design.md, решение 3)")
    void anchorAndRecordMustMatch() {
        String text = "Абзац\n\n[[poll:coffee]]\n\n[[image:%s]]".formatted(FIRST);
        DescriptionAnchors anchors = DescriptionAnchors.parse(text);

        // Якорь без опроса: показать нечего.
        assertThatThrownBy(() -> anchors.requirePollsKnown(Set.of("owner")))
                .as("якорь ссылается на опрос, которого нет в запросе")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coffee");

        // Опрос без якоря: его никто не увидит.
        assertThatThrownBy(() -> anchors.requirePollsMentioned(Set.of("coffee", "owner")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("owner");

        // Картинка без загрузки и загрузка без картинки.
        assertThatThrownBy(() -> anchors.requireImagesKnown(Set.of(SECOND)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> anchors.requireImagesMentioned(Set.of(FIRST, SECOND)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Совпадающий набор якорей и записей проходит (BR-FORMAT-3)")
    void matchingSetsPass() {
        String text = "[[poll:coffee]] и [[image:%s]]".formatted(FIRST);
        DescriptionAnchors anchors = DescriptionAnchors.parse(text);

        anchors.requirePollsKnown(Set.of("coffee"));
        anchors.requirePollsMentioned(Set.of("coffee"));
        anchors.requireImagesKnown(Set.of(FIRST));
        anchors.requireImagesMentioned(Set.of(FIRST));
    }

    @Test
    @DisplayName("Один и тот же якорь дважды — отказ (design.md, решение 3)")
    void duplicatedAnchorIsRejected() {
        String text = "[[poll:coffee]] и снова [[poll:coffee]]";

        assertThatThrownBy(() -> DescriptionAnchors.parse(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("дважды");

        String images = "[[image:%s]] и [[image:%s]]".formatted(FIRST, FIRST);
        assertThatThrownBy(() -> DescriptionAnchors.parse(images))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("дважды");
    }

    @Test
    @DisplayName("Испорченный и незакрытый якорь — отказ, а не тихая потеря (design.md, решение 2)")
    void brokenAnchorIsRejected() {
        assertThatThrownBy(() -> DescriptionAnchors.parse("[[image:не-uuid]]"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("непонятный якорь");

        assertThatThrownBy(() -> DescriptionAnchors.parse("[[video:8f14]]"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("непонятный якорь");

        assertThatThrownBy(() -> DescriptionAnchors.parse("Нужна картинка [[image:" + FIRST))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("незакрытый якорь");
    }

    @Test
    @DisplayName("Квадратные скобки в обычном тексте — не якорь (BR-FORMAT-1)")
    void plainBracketsAreNotAnchors() {
        DescriptionAnchors anchors = DescriptionAnchors.parse(
                "Список [1] и ссылка [тут](https://example.org)");

        assertThat(anchors.imageIds()).isEmpty();
        assertThat(anchors.pollKeys()).isEmpty();
    }

    @Test
    @DisplayName("Пустой набор якорей создаётся без описания (BR-FORMAT-1)")
    void emptyAnchors() {
        assertThat(DescriptionAnchors.empty().imageIds()).isEmpty();
        assertThat(DescriptionAnchors.empty().pollKeys()).isEmpty();
        assertThat(DescriptionAnchors.parse(null).pollKeys()).isEmpty();
    }

    @Test
    @DisplayName("Якоря неизменяемы: список нельзя подменить снаружи")
    void anchorsAreImmutable() {
        DescriptionAnchors anchors = DescriptionAnchors.parse("[[poll:coffee]]");

        assertThatThrownBy(() -> anchors.pollKeys().add("other"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(anchors.pollKeys()).isEqualTo(List.of("coffee"));
    }
}

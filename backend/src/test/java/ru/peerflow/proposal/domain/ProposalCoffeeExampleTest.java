package ru.peerflow.proposal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Пример предложения о пилоте кофе (`case/proposal-coffee-pilot.md`) держится
 * правил формата ({@code BR-FORMAT-1}–{@code BR-FORMAT-3}, {@code BR-POLL-2}).
 *
 * <p>Зачем тест на документ: это единственное описание, которое проходит через
 * все правила сразу — предел длины, разметку, три картинки и четыре опроса.
 * Если правила ужесточатся, пример перестанет внедряться, и узнать об этом
 * лучше здесь, а не при ручном показе сообществу.
 *
 * <p>Файл лежит в корне репозитория, а тесты запускаются из каталога
 * {@code backend}, поэтому путь начинается с {@code ..}.
 */
class ProposalCoffeeExampleTest {

    /** Документ примера в корне репозитория. */
    private static final Path EXAMPLE = Path.of("..", "case", "proposal-coffee-pilot.md");

    /** Опросы примера: формат, срок, холодильник и собственник машины. */
    private static final String[] POLL_KEYS = {"format", "term", "fridge", "owner"};

    @Test
    @DisplayName("пример укладывается в предел описания (BR-FORMAT-2)")
    void exampleFitsDescriptionLimit() throws IOException {
        String text = readExample();

        assertThat(text.length())
                .as("описание примера: %d символов, предел %d",
                        text.length(), Proposal.MAX_DESCRIPTION_LENGTH)
                .isLessThanOrEqualTo(Proposal.MAX_DESCRIPTION_LENGTH);
        // Пустое описание прошло бы предел, но правилу не отвечает.
        assertThat(text.strip()).isNotEmpty();
    }

    @Test
    @DisplayName("якоря примера разбираются и не повторяются (BR-FORMAT-3, BR-POLL-2)")
    void exampleAnchorsParse() throws IOException {
        String text = readExample();

        assertThatCode(() -> DescriptionAnchors.parse(text))
                .as("испорченный или повторный якорь — отказ до сохранения")
                .doesNotThrowAnyException();

        DescriptionAnchors anchors = DescriptionAnchors.parse(text);
        assertThat(anchors.pollKeys()).containsExactly(POLL_KEYS);
        assertThat(anchors.imageIds())
                .as("три скриншота оплаты")
                .hasSize(3);
    }

    @Test
    @DisplayName("каждый якорь опроса стоит в тексте один раз и имеет подпись (BR-POLL-2)")
    void eachPollHasItsPlace() throws IOException {
        String text = readExample();

        for (String key : POLL_KEYS) {
            String anchor = "[[poll:" + key + "]]";
            assertThat(countOccurrences(text, anchor))
                    .as("якорь %s встречается ровно один раз", anchor)
                    .isEqualTo(1);
            // Над якорем — заголовок раздела с вопросом: читатель понимает, что
            // за выбор ему предлагают, не открывая опрос отдельно.
            int anchorAt = text.indexOf(anchor);
            String before = text.substring(0, anchorAt);
            assertThat(lastHeading(before))
                    .as("якорь %s стоит в своём разделе, а не под чужим заголовком", anchor)
                    .startsWith("## Опрос:");
        }
    }

    @Test
    @DisplayName("пример называет потолок и обе позиции со ссылками (BR-BUDGET-2)")
    void exampleCarriesPricesAndLinks() throws IOException {
        String text = readExample();

        assertThat(text).contains("42 700 ₽");
        assertThat(text).contains("34 500 ₽");
        assertThat(text).contains("8 200 ₽");
        assertThat(text)
                .as("ссылки ведут на конкретные позиции, а не на главную магазина")
                .contains("https://www.ozon.ru/product/weissgauff-")
                .contains("https://www.ozon.ru/product/holodilnik-");
    }

    @Test
    @DisplayName("пример прямо говорит, что опросы совещательные (BR-POLL-1, BR-POLL-6)")
    void exampleExplainsAdvisoryPolls() throws IOException {
        String text = readExample();

        assertThat(text).contains("совещательные");
        assertThat(text)
                .as("оговорка о том, что деньги двигаются вне платформы")
                .contains("PeerFlow денег не двигает");
    }

    private static String readExample() throws IOException {
        return Files.readString(EXAMPLE.toAbsolutePath().normalize(), StandardCharsets.UTF_8);
    }

    /** Последний заголовок второго уровня перед позицией — то есть раздел. */
    private static String lastHeading(String text) {
        int at = text.lastIndexOf("\n## ");
        return at < 0 ? "" : text.substring(at + 1).strip();
    }

    private static int countOccurrences(String text, String fragment) {
        int count = 0;
        int from = text.indexOf(fragment);
        while (from >= 0) {
            count++;
            from = text.indexOf(fragment, from + fragment.length());
        }
        return count;
    }
}

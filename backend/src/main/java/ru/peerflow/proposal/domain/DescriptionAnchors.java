package ru.peerflow.proposal.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Якоря картинок и опросов внутри описания предложения
 * ({@code BR-FORMAT-3}, {@code BR-POLL-2}, {@code design.md}, решения 2 и 3).
 *
 * <p>Текст описания остаётся текстом: разметка — это markdown
 * ({@code BR-FORMAT-1}), а картинка и опрос стоят в нём отдельным токеном:
 *
 * <pre>
 * [[image:8f14e45f-...]]      [[poll:3c59dc04-...]]
 * </pre>
 *
 * <p>Токен нужен потому, что адрес картинки не приложит токен к {@code <img>}, и
 * сервер ответил бы {@code 401} ({@code design.md}, решение 2). Здесь токен
 * только разбирается — проверка «запись существует и упомянута» живёт в
 * {@link Proposal#describe} вместе с сохранением предложения.
 *
 * <p>Ключ опроса придумывает клиент: автор вставляет его в текст до отправки, а
 * записи на сервере ещё нет. Идентификатор картинки, наоборот, выдаёт сервер
 * после загрузки ({@code design.md}, решение 3).
 */
public record DescriptionAnchors(
        List<UUID> imageIds,
        List<String> pollKeys
) {

    /** Якорь картинки: {@code [[image:<uuid>]]}. */
    private static final Pattern IMAGE = Pattern.compile(
            "\\[\\[image:([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"
                    + "-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})]]");

    /** Якорь опроса: {@code [[poll:<key>]]}. */
    private static final Pattern POLL = Pattern.compile("\\[\\[poll:([A-Za-z0-9_-]{1,64})]]");

    /** Любой токен вида {@code [[...]]} — чтобы заметить испорченный якорь. */
    private static final Pattern TOKEN = Pattern.compile("\\[\\[[^\\]]*]]");

    public DescriptionAnchors {
        imageIds = List.copyOf(imageIds);
        pollKeys = List.copyOf(pollKeys);
    }

    /**
     * Разбирает якоря описания.
     *
     * <p>Проверяется форма, а не существование записей: токен с испорченным
     * идентификатором или незнакомым видом — это ошибка автора, и лучше
     * отказать до сохранения, чем показать читателю пустое место.
     *
     * @param description текст описания
     * @return якоря в порядке первого появления
     * @throws IllegalArgumentException если токен испорчен или повторяется
     */
    public static DescriptionAnchors parse(String description) {
        String text = description == null ? "" : description;

        List<UUID> images = new ArrayList<>();
        Set<UUID> seenImages = new LinkedHashSet<>();
        Matcher imageMatcher = IMAGE.matcher(text);
        while (imageMatcher.find()) {
            UUID id = UUID.fromString(imageMatcher.group(1));
            if (!seenImages.add(id)) {
                throw new IllegalArgumentException(
                        "картинка " + id + " вставлена в описание дважды");
            }
            images.add(id);
        }

        List<String> polls = new ArrayList<>();
        Set<String> seenPolls = new LinkedHashSet<>();
        Matcher pollMatcher = POLL.matcher(text);
        while (pollMatcher.find()) {
            String key = pollMatcher.group(1);
            if (!seenPolls.add(key)) {
                throw new IllegalArgumentException(
                        "опрос " + key + " вставлен в описание дважды");
            }
            polls.add(key);
        }

        requireNoBrokenTokens(text);
        return new DescriptionAnchors(images, polls);
    }

    /**
     * Описание без единого якоря — самый частый и самый старый случай.
     *
     * @param description текст описания
     * @return якоря без картинок и опросов
     */
    public static DescriptionAnchors empty() {
        return new DescriptionAnchors(List.of(), List.of());
    }

    /**
     * Все ли загруженные картинки упомянуты в тексте.
     *
     * <p>Картинка без якоря — «висячий» файл: он занимает место и не виден
     * читателю. Идентификатор выдаёт сервер, и автор мог загрузить файл, но
     * забыть вставить его в текст, — это ошибка, которую видно только здесь.
     *
     * @param uploaded идентификаторы загруженных картинок
     * @throws IllegalArgumentException если какая-то картинка не вставлена
     */
    public void requireImagesMentioned(Set<UUID> uploaded) {
        for (UUID id : uploaded) {
            if (!imageIds.contains(id)) {
                throw new IllegalArgumentException(
                        "загруженная картинка не вставлена в описание");
            }
        }
    }

    /**
     * Все ли опросы упомянуты в тексте.
     *
     * @param keys ключи присланных опросов
     * @throws IllegalArgumentException если какой-то опрос не вставлен
     */
    public void requirePollsMentioned(Set<String> keys) {
        for (String key : keys) {
            if (!pollKeys.contains(key)) {
                throw new IllegalArgumentException(
                        "опрос " + key + " не вставлен в описание");
            }
        }
    }

    /**
     * Ссылается ли текст на картинку, которой нет в этом запросе.
     *
     * @param uploaded загруженные картинки
     * @throws IllegalArgumentException если якорь указывает в пустоту
     */
    public void requireImagesKnown(Set<UUID> uploaded) {
        for (UUID id : imageIds) {
            if (!uploaded.contains(id)) {
                throw new IllegalArgumentException(
                        "картинка из описания не загружена");
            }
        }
    }

    /**
     * Ссылается ли текст на опрос, которого нет в этом запросе.
     *
     * @param keys присланные опросы
     * @throws IllegalArgumentException если якорь указывает в пустоту
     */
    public void requirePollsKnown(Set<String> keys) {
        for (String key : pollKeys) {
            if (!keys.contains(key)) {
                throw new IllegalArgumentException(
                        "опрос " + key + " из описания не передан");
            }
        }
    }

    /**
     * Идентификаторы картинок в порядке появления.
     *
     * @return неизменяемый список
     */
    @Override
    public List<UUID> imageIds() {
        return imageIds;
    }

    /**
     * Ключи опросов в порядке появления.
     *
     * @return неизменяемый список
     */
    @Override
    public List<String> pollKeys() {
        return pollKeys;
    }

    /**
     * Испорченный токен нельзя молча оставить текстом: автор не заметит потери.
     *
     * <p>Сначала убираем распознанные якоря, а затем смотрим, остался ли
     * где-нибудь открывающий {@code [[}: такой токен не закроется и потеряет
     * картинку или опрос.
     */
    private static void requireNoBrokenTokens(String text) {
        String leftovers = IMAGE.matcher(text).replaceAll("");
        leftovers = POLL.matcher(leftovers).replaceAll("");
        Matcher token = TOKEN.matcher(leftovers);
        if (token.find()) {
            throw new IllegalArgumentException(
                    "непонятный якорь в описании: " + token.group());
        }
        if (leftovers.contains("[[")) {
            throw new IllegalArgumentException("незакрытый якорь в описании");
        }
    }
}

package ru.peerflow.proposal.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.proposal.service.ProposalFormatNotFoundException;
import ru.peerflow.proposal.service.ProposalFormatService;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.service.ProposalSort;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.DecisionVoteRequest;
import ru.peerflow.proposal.web.dto.PollResponse;
import ru.peerflow.proposal.web.dto.PollVoteRequest;
import ru.peerflow.proposal.web.dto.ProposalImageResponse;
import ru.peerflow.proposal.web.dto.ProposalMarkRequest;
import ru.peerflow.proposal.web.dto.ProposalResponse;

/**
 * Предложения сообщества ({@code BR-OVER-2}, {@code BR-LIFE-1},
 * {@code BR-RANK-5}, {@code BR-VOTE-4}).
 *
 * <p>Всё закрыто токеном и членством ({@code BR-PRIV-1}): предложения — контент
 * сообщества. Внести предложение и голосовать может только действующий член
 * ({@code BR-VOTE-1}).
 *
 * <p>Картинки и опросы описания живут здесь же, но отдельными адресами
 * ({@code BR-FORMAT-3}, {@code BR-POLL-3}): опрос — не голос «делаем / не
 * делаем», и смешивать их в одном запросе значило бы однажды перепутать шкалы
 * ({@code BR-VOTE-6}).
 */
@RestController
@RequestMapping("/api/proposals")
@RequiredArgsConstructor
public class ProposalController {

    private final ProposalService proposalService;
    private final ProposalFormatService formatService;

    /**
     * Предложения без решения ({@code BR-RANK-5}, {@code BR-RANK-4}).
     *
     * <p>Задачи в этот ответ не входят: «Задачи» и «Предложения» — разные
     * страницы со своими адресами и сортировками ({@code design.md},
     * решение 8). Принятое предложение уходит в раздел задач и здесь больше не
     * показывается ({@code BR-RANK-5}).
     *
     * @param sort           сортировка предложений: {@code RELEVANT},
     *                       {@code BUDGET}, {@code NEW}; по умолчанию «По делу»
     *                       ({@code BR-RANK-4})
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return предложения в порядке, посчитанном сервером
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ProposalResponse> list(
            @RequestParam(name = "sort", required = false) String sort,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return proposalService.list(memberId, ProposalSort.parse(sort));
    }

    /**
     * Одно предложение с голосами.
     *
     * @param proposalId     предложение
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return предложение глазами клиента
     */
    @GetMapping(path = "/{proposalId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ProposalResponse get(@PathVariable UUID proposalId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return proposalService.get(memberId, proposalId);
    }

    /**
     * Вносит предложение ({@code BR-OVER-2}, {@code BR-LIFE-1}).
     *
     * @param request        тема, описание и обязательный бюджет
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с предложением
     */
    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProposalResponse> create(
            @Valid @RequestBody CreateProposalRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(proposalService.create(memberId, request));
    }

    /**
     * Голосует «делаем / не делаем» или меняет голос
     * ({@code BR-VOTE-4}, {@code BR-VOTE-13}).
     *
     * @param proposalId     предложение
     * @param request        «делаем» или «не делаем»
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return предложение после голосования
     */
    @PostMapping(
            path = "/{proposalId}/votes",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ProposalResponse vote(@PathVariable UUID proposalId,
                                 @Valid @RequestBody DecisionVoteRequest request,
                                 Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return proposalService.vote(memberId, proposalId, request.inFavor());
    }

    /**
     * Ставит или меняет метку «по делу» на предложении ({@code BR-REL-1},
     * {@code BR-RANK-6}).
     *
     * <p>Отдельная точка от голосования осознанно: метка и голос — разные
     * шкалы ({@code BR-VOTE-6}), и смешивать их в одном запросе значило бы
     * позволить клиенту однажды перепутать одно с другим.
     *
     * @param proposalId     предложение
     * @param request        вид метки
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return предложение после метки
     */
    @PostMapping(
            path = "/{proposalId}/marks",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ProposalResponse mark(@PathVariable UUID proposalId,
                                 @Valid @RequestBody ProposalMarkRequest request,
                                 Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return proposalService.react(memberId, proposalId, request.kind());
    }

    /**
     * Загружает картинку описания ({@code BR-FORMAT-3}).
     *
     * <p>Файл принимается до внесения предложения: автор получает его
     * идентификатор и вставляет в текст якорь {@code [[image:<id>]]}
     * ({@code design.md}, решение 3). Отказ по размеру или типу приходит здесь
     * же — до того, как предложение отправлено, и введённый текст не теряется
     * ({@code BR-WEB-7}).
     *
     * @param file           файл изображения
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с идентификатором и адресом файла
     */
    @PostMapping(
            path = "/images",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProposalImageResponse> uploadImage(
            @RequestPart("file") MultipartFile file, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(formatService.upload(memberId, file));
    }

    /**
     * Отдаёт картинку описания ({@code BR-FORMAT-3}, {@code BR-PRIV-1}).
     *
     * <p>Отдаём {@code inline} и без кэширования: браузер не должен держать
     * картинку закрытого контента после выхода, а {@code <img>} по обычному
     * адресу не приложил бы токен — файл качает клиент ({@code BR-WEB-12}).
     *
     * @param imageId        изображение
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return файл изображения
     */
    @GetMapping(path = "/images/{imageId}")
    public ResponseEntity<Resource> image(@PathVariable UUID imageId,
                                          Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        ProposalFormatService.StoredImage found = formatService.file(memberId, imageId);
        Path path = found.path();
        Resource resource = new FileSystemResource(path);
        long size;
        try {
            size = Files.size(path);
        } catch (IOException e) {
            // Файл исчез между проверкой и чтением размера — для клиента это
            // то же самое, что его нет.
            throw new ProposalFormatNotFoundException(imageId);
        }
        return ResponseEntity.ok()
                // Тип берём из записи: его определили при загрузке по
                // расширению. Повторно угадывать по пути не нужно.
                .contentType(MediaType.parseMediaType(found.contentType()))
                .contentLength(size)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().build().toString())
                .body(resource);
    }

    /**
     * Отвечает на совещательный опрос ({@code BR-POLL-3}).
     *
     * <p>Отдельный адрес от голосования «делаем / не делаем» осознанно: это
     * разные шкалы ({@code BR-POLL-1}, {@code BR-VOTE-6}), и общий адрес
     * позволил бы клиенту однажды перепутать одно с другим.
     *
     * @param proposalId     предложение
     * @param pollKey        ключ опроса
     * @param request        выбранный вариант
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return опрос с обновлённым итогом
     */
    @PostMapping(
            path = "/{proposalId}/polls/{pollKey}/votes",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public PollResponse answerPoll(@PathVariable UUID proposalId,
                                   @PathVariable String pollKey,
                                   @Valid @RequestBody PollVoteRequest request,
                                   Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return formatService.answer(memberId, proposalId, pollKey, request.optionId());
    }
}

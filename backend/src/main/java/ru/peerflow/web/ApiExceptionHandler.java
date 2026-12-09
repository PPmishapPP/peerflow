package ru.peerflow.web;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.auth.service.AvatarNotFoundException;
import ru.peerflow.auth.service.InvalidCredentialsException;
import ru.peerflow.auth.service.LoginAlreadyTakenException;
import ru.peerflow.community.service.JoinRequestAlreadySubmittedException;
import ru.peerflow.community.service.JoinRequestNotFoundException;
import ru.peerflow.community.service.MemberNotFoundException;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.discussion.service.MessageNotFoundException;
import ru.peerflow.legitimacy.service.CandidateNotFoundException;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.service.ProposalFormatNotFoundException;
import ru.peerflow.proposal.service.ProposalNotFoundException;
import ru.peerflow.recognition.service.InsufficientRecognitionException;
import ru.peerflow.recognition.service.RecognitionTargetException;
import ru.peerflow.report.service.AttachmentNotFoundException;
import ru.peerflow.report.service.CommentNotFoundException;
import ru.peerflow.report.service.ReportNotFoundException;
import ru.peerflow.shared.storage.StorageFailureException;
import ru.peerflow.subtask.service.SubtaskNotFoundException;
import ru.peerflow.standing.service.StandingCostExceededException;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Перевод исключений предметной области в HTTP-ответы.
 *
 * <p>Клиенту нужен код состояния и понятное сообщение, а не стектрейс.
 * Используется {@link ProblemDetail} из Spring — это стандартный формат
 * {@code application/problem+json}, его одинаково удобно разбирать на Android.
 *
 * <p>Что важно для безопасности: неверный логин и неверный пароль дают один и
 * тот же ответ ({@code BR-JOIN-1}) — иначе сервер подсказывал бы, какие логины
 * существуют.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    /**
     * Логин занят: повторная регистрация невозможна, человеку нужно выбрать
     * другой логин.
     */
    @ExceptionHandler(LoginAlreadyTakenException.class)
    public ProblemDetail onLoginTaken(LoginAlreadyTakenException e) {
        return problem(HttpStatus.CONFLICT, "Логин уже занят", e.getMessage());
    }

    /**
     * Неверная пара логин/пароль. Ответ намеренно общий.
     */
    @ExceptionHandler(InvalidCredentialsException.class)
    public ProblemDetail onInvalidCredentials(InvalidCredentialsException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Вход не выполнен", e.getMessage());
    }

    /**
     * Токен валиден, но аккаунта в базе нет (например, помечен удалённым,
     * {@code BR-PRIV-2}). Клиент должен выйти из аккаунта и войти снова.
     */
    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail onAccountNotFound(AccountNotFoundException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Аккаунт недоступен",
                "войдите в аккаунт повторно");
    }

    /**
     * Вложение не принято: пустой файл, неподдерживаемый тип или слишком
     * большой размер.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail onUploadTooLarge(MaxUploadSizeExceededException e) {
        return problem(HttpStatus.BAD_REQUEST, "Файл слишком большой",
                "аватар не должен превышать допустимый размер");
    }

    /**
     * Тело запроса не читается: битый JSON, не тот тип поля и т.п.
     *
     * <p>Отдельный обработчик нужен, потому что Spring, не найдя точного
     * совпадения, подбирает обработчик и по <em>причине</em> исключения
     * ({@code ExceptionHandlerMethodResolver#resolveExceptionMapping}). Причина
     * {@code HttpMessageNotReadableException} — исключение разбора JSON, и оно
     * тоже {@code IOException}. Без явного обработчика часть таких ошибок
     * уходила бы в общий разбор как сбой чтения тела.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail onUnreadableBody(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "Некорректный запрос",
                "тело запроса не удалось прочитать");
    }

    /**
     * Не удалось записать вложение на диск. Это наша проблема, не человека —
     * поэтому {@code 500}, а не {@code 400}.
     *
     * <p>Раньше здесь стоял обработчик {@code IOException} целиком. Он ловил
     * не только отказ диска, но и любое другое {@code IOException}, включая
     * штатный разрыв соединения с SSE-подписчиком
     * ({@code AsyncRequestNotUsableException}). Ответ {@code application/problem+json}
     * в уже открытый поток {@code text/event-stream} не влезает, и вместо
     * тихого отключения в лог попадал стек. Теперь сбой хранилища приходит
     * своим типом, а посторонние {@code IOException} идут обычным путём
     * контейнера.
     */
    @ExceptionHandler(StorageFailureException.class)
    public ProblemDetail onStorageFailure(StorageFailureException e) {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось сохранить файл",
                "попробуйте позже");
    }

    /**
     * Некорректные входные данные, которые не поймала валидация DTO.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail onIllegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Некорректные данные", e.getMessage());
    }

    /**
     * Сумма подписок не помещается в дневную норму признания
     * ({@code BR-WORK-3}).
     *
     * <p>{@code 409}, а не {@code 400}: данные верны, отказать может только
     * текущее состояние подписок. Причина видна человеку, чтобы он мог
     * отказаться от другой подписки и повторить.
     */
    @ExceptionHandler(StandingCostExceededException.class)
    public ProblemDetail onStandingCostExceeded(StandingCostExceededException e) {
        ProblemDetail detail = problem(HttpStatus.CONFLICT,
                "Норма признания уже занята", e.getMessage());
        detail.setProperty("norm", e.norm());
        detail.setProperty("required", e.required());
        return detail;
    }

    /**
     * Действие доступно только действующему члену сообщества
     * ({@code BR-VOTE-1}, {@code BR-PRIV-1}).
     */
    @ExceptionHandler(MembershipRequiredException.class)
    public ProblemDetail onMembershipRequired(MembershipRequiredException e) {
        return problem(HttpStatus.FORBIDDEN, "Нужно членство в сообществе", e.getMessage());
    }

    /**
     * Заявка на вступление не найдена — скорее всего, её уже рассмотрели,
     * пока экран был открыт.
     */
    @ExceptionHandler(JoinRequestNotFoundException.class)
    public ProblemDetail onJoinRequestNotFound(JoinRequestNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Заявка не найдена", e.getMessage());
    }

    /**
     * Заявка уже подана и рассматривается ({@code BR-JOIN-4}).
     */
    @ExceptionHandler(JoinRequestAlreadySubmittedException.class)
    public ProblemDetail onJoinRequestAlreadySubmitted(JoinRequestAlreadySubmittedException e) {
        return problem(HttpStatus.CONFLICT, "Заявка уже подана", e.getMessage());
    }

    /**
     * Предложение не найдено: его нет или оно в другом сообществе
     * ({@code BR-PRIV-1}).
     *
     * <p>Оба случая неразличимы осознанно: иначе по разнице кодов можно было
     * бы узнать, какие предложения существуют в чужом сообществе.
     */
    @ExceptionHandler(ProposalNotFoundException.class)
    public ProblemDetail onProposalNotFound(ProposalNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Предложение не найдено", e.getMessage());
    }

    /**
     * Изображение или опрос описания не найдены ({@code BR-PRIV-1},
     * {@code BR-FORMAT-3}).
     *
     * <p>Чужой файл и отсутствующий дают один ответ осознанно: иначе перебором
     * можно было бы узнать, что загружено в другом сообществе.
     */
    @ExceptionHandler(ProposalFormatNotFoundException.class)
    public ProblemDetail onProposalFormatNotFound(ProposalFormatNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Оформление не найдено", e.getMessage());
    }

    /**
     * Сообщение не найдено: его нет или оно в другом сообществе
     * ({@code BR-PRIV-1}).
     *
     * <p>Оба случая неразличимы осознанно — как и с предложениями.
     */
    @ExceptionHandler(MessageNotFoundException.class)
    public ProblemDetail onMessageNotFound(MessageNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Сообщение не найдено", e.getMessage());
    }

    /**
     * Задача не найдена: её нет или она в другом сообществе ({@code BR-PRIV-1}).
     *
     * <p>Код тот же, что у предложения: адрес задачи — такая же поверхность, и
     * разные коды выдали бы, какие задачи существуют в чужом сообществе.
     */
    @ExceptionHandler(TaskNotFoundException.class)
    public ProblemDetail onTaskNotFound(TaskNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Задача не найдена", e.getMessage());
    }

    /**
     * Подзадача не найдена: её нет, она в другой задаче или в другом сообществе
     * ({@code BR-PRIV-1}).
     *
     * <p>Код тот же, что у задачи: адрес подзадачи — такая же поверхность, и
     * разные коды выдали бы, какие подзадачи существуют в чужом сообществе.
     */
    @ExceptionHandler(SubtaskNotFoundException.class)
    public ProblemDetail onSubtaskNotFound(SubtaskNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Подзадача не найдена", e.getMessage());
    }

    /**
     * Отчёт не найден: его нет или он в другом сообществе ({@code BR-PRIV-1}).
     */
    @ExceptionHandler(ReportNotFoundException.class)
    public ProblemDetail onReportNotFound(ReportNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Отчёт не найден", e.getMessage());
    }

    /**
     * Комментарий к отчёту не найден: его нет или он в другом сообществе
     * ({@code BR-PRIV-1}).
     */
    @ExceptionHandler(CommentNotFoundException.class)
    public ProblemDetail onCommentNotFound(CommentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Комментарий не найден", e.getMessage());
    }

    /**
     * Кандидат не найден среди членов своего сообщества ({@code BR-PRIV-1}).
     *
     * <p>Чужой аккаунт неотличим от несуществующего — иначе по коду ответа
     * можно было бы выяснить, кто ещё есть в системе.
     */
    @ExceptionHandler(CandidateNotFoundException.class)
    public ProblemDetail onCandidateNotFound(CandidateNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Кандидат не найден", e.getMessage());
    }

    /**
     * Член сообщества не найден: его нет, он удалён или состоит в другом
     * сообществе ({@code BR-PRIV-1}, {@code BR-JOIN-8}).
     *
     * <p>Оба случая неразличимы осознанно: сервер не подтверждает даже
     * существование человека из другого сообщества.
     */
    @ExceptionHandler(MemberNotFoundException.class)
    public ProblemDetail onMemberNotFound(MemberNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Член сообщества не найден", e.getMessage());
    }

    /**
     * Отчёт или трату бюджета пытается сделать не лидер задачи
     * ({@code BR-LIFE-6}, {@code BR-BUDGET-4}).
     *
     * <p>Задача видна человеку и он член сообщества, но исполнительного
     * мандата у него нет — поэтому {@code 403}, а не {@code 404}.
     */
    @ExceptionHandler(NotLeaderException.class)
    public ProblemDetail onNotLeader(NotLeaderException e) {
        return problem(HttpStatus.FORBIDDEN, "Нужен мандат лидера", e.getMessage());
    }

    /**
     * Файл отчёта не найден: его нет или он в другом сообществе
     * ({@code BR-PRIV-1}).
     *
     * <p>Оба случая неразличимы осознанно — как и с предложениями.
     */
    @ExceptionHandler(AttachmentNotFoundException.class)
    public ProblemDetail onAttachmentNotFound(AttachmentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Файл не найден", e.getMessage());
    }

    /**
     * Фото профиля не найдено или недоступно ({@code BR-PRIV-1},
     * {@code BR-JOIN-7}).
     *
     * <p>Отсутствие снимка и запрет на чужое сообщество дают один ответ:
     * иначе перебором можно было бы узнать, у кого есть фотография.
     */
    @ExceptionHandler(AvatarNotFoundException.class)
    public ProblemDetail onAvatarNotFound(AvatarNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Фото не найдено", "фото профиля недоступно");
    }

    /**
     * Нарушено состояние домена: заявка уже решена, голос уже подан
     * ({@code BR-VOTE-2}), аккаунт уже в сообществе ({@code BR-JOIN-2}).
     *
     * <p>Это не ошибка ввода — данные в порядке, но действие уже не имеет
     * смысла. Поэтому {@code 409}, а не {@code 400}.
     */
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail onIllegalState(IllegalStateException e) {
        return problem(HttpStatus.CONFLICT, "Действие уже невозможно", e.getMessage());
    }

    /**
     * Не хватает признания на жест ({@code BR-RECOG-3}).
     *
     * <p>Запас считается на момент действия, и клиентское число может
     * устареть: это не ошибка ввода, поэтому {@code 409}, а не {@code 400}.
     */
    @ExceptionHandler(InsufficientRecognitionException.class)
    public ProblemDetail onInsufficientRecognition(InsufficientRecognitionException e) {
        return problem(HttpStatus.CONFLICT, "Не хватает признания", e.getMessage());
    }

    /**
     * У работы нет исполнителя, а признание передают за работу
     * ({@code BR-RECOG-3}).
     *
     * <p>Награждать некого: данные верны, но действие сейчас не имеет смысла.
     * Поэтому {@code 409}, а не {@code 400}.
     */
    @ExceptionHandler(RecognitionTargetException.class)
    public ProblemDetail onRecognitionTarget(RecognitionTargetException e) {
        return problem(HttpStatus.CONFLICT, "Признать некого", e.getMessage());
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}

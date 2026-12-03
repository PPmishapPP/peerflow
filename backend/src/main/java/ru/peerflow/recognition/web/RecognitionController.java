package ru.peerflow.recognition.web;

import java.util.UUID;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.recognition.service.RecognitionService;
import ru.peerflow.recognition.web.dto.GiveRecognitionRequest;
import ru.peerflow.recognition.web.dto.RecognitionSupplyResponse;

/**
 * Признание: свой запас и жест ({@code BR-RECOG-1} – {@code BR-RECOG-3}).
 *
 * <p>Отдельный адрес, а не поля задачи: жест адресован работе, но живёт в
 * экономике признания, а не в карточке задачи. Пять разных поверхностей
 * (задача, подзадача, два профиля) ссылаются на одно действие, и дублировать
 * его в каждой значило бы развести правило «хватит ли запаса» по экранам.
 *
 * <p>Свой запас читается отдельно от профиля: форма благодарности нуждается в
 * остатке и норме на момент показа, а профиль собирает свой ответ из блоков и
 * не обязан тянуть их на каждый экран.
 */
@RestController
@RequestMapping("/api/recognition")
@RequiredArgsConstructor
public class RecognitionController {

    private final RecognitionService recognitionService;

    /**
     * Свой запас признания ({@code BR-RECOG-2}).
     *
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return остаток, норма и потолок
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public RecognitionSupplyResponse supply(Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        var supply = recognitionService.supplyOf(memberId);
        return new RecognitionSupplyResponse(supply.balance(), supply.norm(), supply.cap());
    }

    /**
     * Передаёт признание за работу ({@code BR-RECOG-3}).
     *
     * @param request        за какую работу и сколько единиц
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с новым остатком
     */
    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RecognitionSupplyResponse> give(
            @Valid @RequestBody GiveRecognitionRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        recognitionService.give(memberId, request);
        var supply = recognitionService.supplyOf(memberId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new RecognitionSupplyResponse(supply.balance(), supply.norm(), supply.cap()));
    }
}

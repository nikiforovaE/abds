package org.example.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.example.repository.ClickHouseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

@Tag(name = "Readings", description = "Управление показаниями счётчиков")
@RestController
public class ReadingController {

    private final ClickHouseRepository repository;

    public ReadingController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @Operation(
            summary = "Передача показаний",
            description = "Сохраняет показания счётчика за дату. Повторная передача за ту же дату создаёт корректировку"
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Показание успешно сохранено"
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Невалидные поля в запросе",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"day_kw\\\" field\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "Объект недвижимости, собственник, счётчик или тариф не найдены",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @PostMapping("/realty/{id}/readings")
    public ResponseEntity<?> postReading(
            @Parameter(description = "Идентификатор объекта недвижимости", example = "1")
            @PathVariable Long id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Данные переданных показаний",
                    content = @Content(
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "user_id": 1,
                                                "gauge_id": 1,
                                                "tariff_id": 1,
                                                "reading_date": "2026-10-01",
                                                "day_kw": 1250,
                                                "night_kw": 300
                                            }
                                            """
                            )
                    )
            )
            @RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"user_id\" field"));
        }

        if (!(body.get("user_id") instanceof Number userNum) || userNum.longValue() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"user_id\" field"));
        }
        if (!(body.get("gauge_id") instanceof Number gaugeNum) || gaugeNum.longValue() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"gauge_id\" field"));
        }
        if (!(body.get("tariff_id") instanceof Number tariffNum) || tariffNum.longValue() <= 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"tariff_id\" field"));
        }
        if (!(body.get("reading_date") instanceof String readingDate)) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"reading_date\" field"));
        }
        try {
            LocalDate.parse(readingDate);
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"reading_date\" field"));
        }
        if (!(body.get("day_kw") instanceof Number dayNum) || dayNum.intValue() < 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"day_kw\" field"));
        }
        if (!(body.get("night_kw") instanceof Number nightNum) || nightNum.intValue() < 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"night_kw\" field"));
        }

        long userId = userNum.longValue();
        long gaugeId = gaugeNum.longValue();
        long tariffId = tariffNum.longValue();

        if (!repository.realtyExists(id)
                || !repository.userExists(userId)
                || !repository.gaugeExists(gaugeId)
                || !repository.tariffExists(tariffId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Not found"));
        }

        repository.insertReading(id, userId, tariffId, gaugeId, readingDate, dayNum.intValue(), nightNum.intValue());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @Operation(
            summary = "Показания за период",
            description = "Возвращает список актуальных показаний по дням за указанный период с учетом корректировок."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Список показаний успешно получен",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "readings": [
                                                    {
                                                        "reading_date": "2026-10-01",
                                                        "user_id": 1,
                                                        "tariff_id": 1,
                                                        "gauge_id": 1,
                                                        "day_kw": 1250,
                                                        "night_kw": 300
                                                    }
                                                ],
                                                "count": 1
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Невалидный период дат",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"date_from\\\" parameter\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "Объект недвижимости не найден",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @GetMapping("/realty/{id}/readings")
    public ResponseEntity<?> getReadings(
            @Parameter(description = "Идентификатор объекта недвижимости", example = "1")
            @PathVariable Long id,
            @Parameter(description = "Начальная дата периода (YYYY-MM-DD)", example = "2026-10-01")
            @RequestParam(required = false) String date_from,
            @Parameter(description = "Конечная дата периода (YYYY-MM-DD)", example = "2026-10-31")
            @RequestParam(required = false) String date_to) {

        LocalDate from;
        LocalDate to;
        try {
            if (date_from == null) throw new IllegalArgumentException();
            from = LocalDate.parse(date_from);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"date_from\" parameter"));
        }

        try {
            if (date_to == null) throw new IllegalArgumentException();
            to = LocalDate.parse(date_to);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"date_to\" parameter"));
        }

        if (from.isAfter(to)) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"date_from\" parameter"));
        }

        if (!repository.realtyExists(id)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Not found"));
        }

        List<Map<String, Object>> readings = repository.getReadings(id, date_from, date_to);
        return ResponseEntity.ok(Map.of(
                "readings", readings,
                "count", readings.size()
        ));
    }
}
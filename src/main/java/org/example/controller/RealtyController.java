package org.example.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.example.repository.ClickHouseRepository;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Realty", description = "Управление объектами недвижимости и приборами учёта")
@RestController
@RequestMapping("/realty")
public class RealtyController {

    private final ClickHouseRepository repository;

    public RealtyController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @Operation(
            summary = "Объект недвижимости",
            description = "Возвращает информацию об объекте недвижимости по его идентификатору."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Объект успешно найден",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "id": 1,
                                                "address": "г. Москва, улица Пушкина, дом Колотушкина",
                                                "square": 41,
                                                "type": "flat",
                                                "number": "1021",
                                                "rooms": 2,
                                                "floor": 10,
                                                "porch": 1
                                            }
                                            """
                            )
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
    @GetMapping("/{id}")
    public ResponseEntity<?> getRealty(
            @Parameter(description = "Идентификатор объекта недвижимости", example = "1")
            @PathVariable Long id) {
        return ResponseEntity.ok(repository.getRealty(id));
    }

    @Operation(
            summary = "Установка/замена счётчика",
            description = "Аннулирует текущую активную установку счётчика и устанавливает новый счётчик."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Установка счётчика успешно сохранена"
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Невалидный идентификатор счётчика",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"gauge_id\\\" field\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "Объект недвижимости или счётчик не найдены",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @PostMapping("/{id}/gauges")
    public ResponseEntity<?> postGaugeBinding(
            @Parameter(description = "Идентификатор объекта недвижимости", example = "1")
            @PathVariable Long id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Данные для привязки счётчика",
                    content = @Content(
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "gauge_id": 2
                                            }
                                            """
                            )
                    )
            )
            @RequestBody(required = false) Map<String, Object> body) {
        if (body == null || !(body.get("gauge_id") instanceof Number gaugeNum)) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"gauge_id\" field"));
        }
        long gaugeId = gaugeNum.longValue();
        if (gaugeId <= 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"gauge_id\" field"));
        }

        if (!repository.realtyExists(id) || !repository.gaugeExists(gaugeId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Not found"));
        }

        long currentVersion = 0L;
        Long activeGaugeId = null;
        try {
            Map<String, Object> active = repository.getActiveGaugeBinding(id);
            currentVersion = ((Number) active.get("version")).longValue();
            activeGaugeId = ((Number) active.get("gauge_id")).longValue();
        } catch (EmptyResultDataAccessException ignored) {
        }

        if (activeGaugeId != null) {
            repository.insertGaugeBinding(activeGaugeId, id, -1, currentVersion);
        }

        repository.insertGaugeBinding(gaugeId, id, 1, currentVersion + 1);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }
}
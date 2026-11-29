package org.example.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.example.repository.ClickHouseRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@Tag(name = "Tariffs", description = "Управление тарифными планами")
@RestController
public class TariffController {

    private final ClickHouseRepository repository;

    public TariffController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @Operation(
            summary = "Тариф на дату",
            description = "Возвращает версию тарифа, действовавшую на указанную дату"
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Версия тарифа успешно найдена",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "id": 1,
                                                "name": "День–Ночь",
                                                "price_day_kwph": 620,
                                                "price_night_kwph": 310,
                                                "valid_from": "2026-07-01 00:00:00",
                                                "valid_to": "2099-01-01 00:00:00"
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Параметр date не указан или имеет неверный формат",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"date\\\" parameter\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "На указанную дату версия тарифа не найдена",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @GetMapping("/tariffs")
    public ResponseEntity<?> getTariff(
            @Parameter(description = "Дата для поиска активного тарифа (YYYY-MM-DD)", example = "2026-10-27", required = true)
            @RequestParam(required = false) String date) {
        if (date == null || date.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"date\" parameter"));
        }

        try {
            LocalDate.parse(date);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"date\" parameter"));
        }

        return ResponseEntity.ok(repository.getTariffByDate(date + " 00:00:00"));
    }
}
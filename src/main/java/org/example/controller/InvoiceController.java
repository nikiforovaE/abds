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

import java.util.List;
import java.util.Map;

@Tag(name = "Invoices", description = "Управление счетами объектов недвижимости")
@RestController
public class InvoiceController {

    private final ClickHouseRepository repository;

    public InvoiceController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @Operation(
            summary = "Счета объекта",
            description = "Возвращает список счетов для указанного объекта недвижимости."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Список счетов успешно получен",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "invoices": [
                                                    {
                                                        "tariff_id": 1,
                                                        "gauge_id": 1,
                                                        "day_kw": 1250,
                                                        "night_kw": 300,
                                                        "price": 93000,
                                                        "deadline": "2026-11-10",
                                                        "created_at": "2026-10-27 10:00:00"
                                                    }
                                                ],
                                                "count": 36
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Невалидные параметры пагинации",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"limit\\\" parameter\"}")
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
    @GetMapping("/realty/{id}/invoices")
    public ResponseEntity<?> getInvoices(
            @Parameter(description = "Идентификатор объекта недвижимости", example = "1")
            @PathVariable Long id,
            @Parameter(description = "Количество счетов на странице", example = "10")
            @RequestParam(defaultValue = "10") Integer limit,
            @Parameter(description = "Сколько счетов пропустить", example = "0")
            @RequestParam(defaultValue = "0") Integer offset) {

        if (limit < 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"limit\" parameter"));
        }
        if (offset < 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"offset\" parameter"));
        }

        if (!repository.realtyExists(id)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Not found"));
        }

        Long totalCount = repository.countInvoices(id);
        List<Map<String, Object>> invoices = repository.getInvoices(id, limit, offset);

        return ResponseEntity.ok(Map.of(
                "invoices", invoices,
                "count", totalCount != null ? totalCount : 0
        ));
    }
}
package org.example.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.example.repository.ClickHouseRepository;

import java.util.Map;

@Tag(name = "Users", description = "Управление собственниками")
@RestController
@RequestMapping("/users")
public class UserController {

    private final ClickHouseRepository repository;

    public UserController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @Operation(
            summary = "Карточка собственника",
            description = "Возвращает данные собственника по его идентификатору."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Собственник успешно найден",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "id": 1,
                                                "fio": "Иванов Иван Иванович",
                                                "phone": "+79000000001",
                                                "phone_prev": ""
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "Собственник не найден",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @GetMapping("/{id}")
    public ResponseEntity<?> getUser(
            @Parameter(description = "Идентификатор собственника", example = "1")
            @PathVariable Long id) {
        Map<String, Object> user = repository.getUser(id);
        return ResponseEntity.ok(user);
    }

    @Operation(
            summary = "Обновление данных собственника",
            description = "Обновляет данные собственника."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "204",
                    description = "Изменения успешно применены"
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Невалидные данные",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"invalid \\\"fio\\\" field\"}")
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "Собственник не найден",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"message\": \"Not found\"}")
                    )
            )
    })
    @PatchMapping("/{id}")
    public ResponseEntity<?> updateUser(
            @Parameter(description = "Идентификатор собственника", example = "1")
            @PathVariable Long id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Поля для обновления (хотя бы одно из полей fio или phone должно быть передано)",
                    content = @Content(
                            examples = @ExampleObject(
                                    value = """
                                            {
                                                "fio": "Петрова Анна Сергеевна",
                                                "phone": "+79111111111"
                                            }
                                            """
                            )
                    )
            )
            @RequestBody Map<String, String> body) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"fio\" field"));
        }

        String newFio = body.get("fio");
        String newPhone = body.get("phone");
        if (newFio == null && newPhone == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "invalid \"fio\" field"));
        }
        Map<String, Object> existing = repository.getUserForUpdate(id);

        String currentFio = (String) existing.get("fio");
        String currentPhone = (String) existing.get("phone");
        String createdAt = (String) existing.get("created_at");

        String fioToSave = (newFio != null) ? newFio : currentFio;
        String phoneToSave = currentPhone;
        String phonePrevToSave = (String) existing.get("phone_prev");
        if (phonePrevToSave == null) phonePrevToSave = "";

        if (newPhone != null) {
            if (!newPhone.equals(currentPhone)) {
                phonePrevToSave = currentPhone;
                phoneToSave = newPhone;
            }
        }

        repository.updateUserVersion(id, fioToSave, phoneToSave, phonePrevToSave, createdAt);

        return ResponseEntity.noContent().build();
    }
}
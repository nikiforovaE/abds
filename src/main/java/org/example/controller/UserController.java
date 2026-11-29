package org.example.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.example.repository.ClickHouseRepository;

import java.util.Map;

@RestController
@RequestMapping("/users")
public class UserController {

    private final ClickHouseRepository repository;

    public UserController(ClickHouseRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getUser(@PathVariable Long id) {
        Map<String, Object> user = repository.getUser(id);
        return ResponseEntity.ok(user);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> updateUser(@PathVariable Long id, @RequestBody Map<String, String> body) {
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
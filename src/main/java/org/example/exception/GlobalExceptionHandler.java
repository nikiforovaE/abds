package org.example.exception;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Глобальный обработчик исключений для REST-контроллеров приложения.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Обрабатывает исключение {@link EmptyResultDataAccessException}.
     *
     * @param ex перехваченное исключение отсутствия результатов в БД
     * @return объект {@link ResponseEntity} со статусом 404 Not Found и сообщением "Not found"
     */
    @ExceptionHandler(EmptyResultDataAccessException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(EmptyResultDataAccessException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Not found"));
    }

    /**
     * Обрабатывает все прочие непредвиденные исключения.
     *
     * @param ex перехваченное общее исключение
     * @return объект {@link ResponseEntity} со статусом 500 Internal Server Error и текстом ошибки
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleAllExceptions(Exception ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("message", ex.getMessage() != null ? ex.getMessage() : "Internal server error"));
    }
}
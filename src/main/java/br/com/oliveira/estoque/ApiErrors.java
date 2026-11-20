package br.com.oliveira.estoque;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class ApiErrors {
 @ExceptionHandler(BusinessException.class) ResponseEntity<?> business(BusinessException e) {return ResponseEntity.status(e.status).body(Map.of("message",e.getMessage()));}
 @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> duplicate() {return ResponseEntity.status(409).body(Map.of("message","Registro duplicado ou operação incompatível com os dados. Confira SKU, lote, CPF ou repita a venda para recuperar o resultado."));}
 @ExceptionHandler(ConcurrencyFailureException.class) ResponseEntity<?> concurrent() {return ResponseEntity.status(409).body(Map.of("message","Outra operação alterou estes dados. Atualize e tente novamente."));}
 @ExceptionHandler(MethodArgumentNotValidException.class) ResponseEntity<?> validation(MethodArgumentNotValidException e) {
  return ResponseEntity.badRequest().body(Map.of("message","Confira os campos informados.","fields",e.getBindingResult().getFieldErrors().stream().map(f -> f.getField()+": "+f.getDefaultMessage()).toList()));
 }
 @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<?> malformed() {return ResponseEntity.badRequest().body(Map.of("message","Formato de dados inválido."));}
}

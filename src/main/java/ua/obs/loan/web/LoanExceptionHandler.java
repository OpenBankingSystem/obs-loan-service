package ua.obs.loan.web;

import java.util.Map;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import ua.obs.loan.application.LoanProblem;
import ua.obs.loan.infrastructure.security.AccessProblem;

@RestControllerAdvice
public class LoanExceptionHandler {
    @ExceptionHandler(LoanProblem.class) ResponseEntity<?> loan(LoanProblem p) { return error(p.status(),p.code()); }
    @ExceptionHandler(AccessProblem.class) ResponseEntity<?> access(AccessProblem p) { return error(p.httpStatus(),p.code()); }
    @ExceptionHandler({IllegalArgumentException.class,NullPointerException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid(Exception ignored) { return error(400,"INVALID_REQUEST"); }
    @ExceptionHandler({DataIntegrityViolationException.class,OptimisticLockingFailureException.class,PessimisticLockingFailureException.class})
    ResponseEntity<?> conflict(Exception ignored) { return error(409,"PERSISTENCE_CONFLICT"); }
    @ExceptionHandler(DataAccessException.class) ResponseEntity<?> persistence(Exception ignored) { return error(503,"PERSISTENCE_UNAVAILABLE"); }
    private static ResponseEntity<?> error(int status,String code) { return ResponseEntity.status(status).header("Cache-Control","no-store").body(Map.of("code",code)); }
}

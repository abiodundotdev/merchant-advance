package io.github.abiodundotdev.advance.api;

import io.github.abiodundotdev.advance.domain.AdvanceRuleException;
import io.github.abiodundotdev.advance.sales.AdvanceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(AdvanceRuleException.class)
    ProblemDetail rule(AdvanceRuleException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage()); }

    @ExceptionHandler(AdvanceService.AdvanceNotFoundException.class)
    ProblemDetail notFound(AdvanceService.AdvanceNotFoundException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()); }
}

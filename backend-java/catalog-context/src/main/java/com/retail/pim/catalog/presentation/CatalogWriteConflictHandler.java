package com.retail.pim.catalog.presentation;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = ProductEnrichmentController.class)
class CatalogWriteConflictHandler {

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail handleConflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The product changed during this operation. Reload it before submitting a new command.");
    }
}

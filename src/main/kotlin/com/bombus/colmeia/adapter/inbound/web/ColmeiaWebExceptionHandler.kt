package com.bombus.colmeia.adapter.inbound.web

import com.bombus.colmeia.domain.ColmeiaCommandError
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Maps the colmeia context's domain errors to RFC 7807 problem responses without leaking internals. */
@RestControllerAdvice(basePackageClasses = [MeliponarioMapController::class])
class ColmeiaWebExceptionHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ColmeiaCommandError.MeliponarioNotFound::class)
    fun handleMeliponarioNotFound(
        ex: ColmeiaCommandError.MeliponarioNotFound,
        request: HttpServletRequest,
    ): ProblemDetail {
        log.info("Meliponário not found for {}: {}", request.requestURI, ex.message)
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Meliponário not found").apply {
            title = "Not Found"
        }
    }
}

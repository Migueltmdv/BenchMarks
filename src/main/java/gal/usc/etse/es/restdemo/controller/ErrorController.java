package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.exception.TooManyLoginAttemptsException;
import gal.usc.etse.es.utils.patch.exceptions.JsonPatchFailedException;
import io.jsonwebtoken.JwtException;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;

/**
 * Traduce todas las excepciones a respuestas ProblemDetail (RFC 9457):
 * {type, title, status, detail, instance} y, en los errores de validación,
 * un objeto 'errors' con campo -> mensaje. El 'detail' es un mensaje corto
 * en gallego pensado para mostrarlo en la interfaz; nunca se incluyen trazas
 * ni datos internos (los errores inesperados solo se registran en el log).
 */
@RestControllerAdvice
@ApiResponse(responseCode = "400", description = "Petición mal formada ou datos non válidos",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "Sen permisos para a operación",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "404", description = "O recurso non existe",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
public class ErrorController extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ErrorController.class);
    private static final String INTERNAL_ERROR = "Produciuse un erro interno. Téntao de novo máis tarde";

    public static ProblemDetail problem(HttpStatusCode status, String type, String detail) {
        ProblemDetail error = ProblemDetail.forStatusAndDetail(status, detail);
        error.setType(URI.create("/error/" + type));
        return error;
    }

    private static ErrorResponse response(Exception ex, HttpStatus status, String type, String detail) {
        return ErrorResponse.builder(ex, problem(status, type, detail)).build();
    }

    // --- 404: recursos inexistentes ---

    @ExceptionHandler(BenchNotFoundException.class)
    public ErrorResponse handle(BenchNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O banco " + ex.getId() + " non existe");
    }

    @ExceptionHandler(PhotoNotFoundException.class)
    public ErrorResponse handle(PhotoNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "A foto " + ex.getId() + " non existe");
    }

    @ExceptionHandler(ValoracionNotFoundException.class)
    public ErrorResponse handle(ValoracionNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "A valoración " + ex.getId() + " non existe");
    }

    @ExceptionHandler(UsernameNotFoundException.class)
    public ErrorResponse handle(UsernameNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O usuario non existe");
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ErrorResponse handle(NoSuchElementException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O recurso solicitado non existe");
    }

    // --- 401 / 403: autenticación y permisos ---

    @ExceptionHandler(BadCredentialsException.class)
    public ErrorResponse handle(BadCredentialsException ex) {
        return ErrorResponse.builder(ex, problem(HttpStatus.UNAUTHORIZED, "bad-credentials", "Usuario ou contrasinal incorrectos"))
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ErrorResponse handle(InvalidRefreshTokenException ex) {
        return ErrorResponse.builder(ex, problem(HttpStatus.UNAUTHORIZED, "invalid-refresh-token", "A sesión caducou. Inicia sesión de novo"))
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ErrorResponse handle(TooManyLoginAttemptsException ex) {
        return ErrorResponse.builder(ex, problem(HttpStatus.TOO_MANY_REQUESTS, "too-many-requests",
                        "Demasiados intentos de inicio de sesión. Téntao de novo máis tarde"))
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.getRetryAfterSeconds()))
                .build();
    }

    @ExceptionHandler({JwtException.class, AuthenticationException.class})
    public ErrorResponse handleUnauthorized(RuntimeException ex) {
        return ErrorResponse.builder(ex, problem(HttpStatus.UNAUTHORIZED, "unauthorized", "Precisas iniciar sesión"))
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }

    // AccessDeniedException (p. ej. de @PreAuthorize): 401 si no hay usuario, 403 si lo hay.
    @ExceptionHandler(AccessDeniedException.class)
    public ErrorResponse handle(AccessDeniedException ex) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken || !authentication.isAuthenticated()) {
            return handleUnauthorized(ex);
        }
        return response(ex, HttpStatus.FORBIDDEN, "forbidden", "Non tes permiso para realizar esta operación");
    }

    // --- 409: conflictos ---

    @ExceptionHandler(DuplicateUserException.class)
    public ErrorResponse handle(DuplicateUserException ex) {
        return response(ex, HttpStatus.CONFLICT, "duplicated-user", "O usuario " + ex.getUser().getUsername() + " xa existe");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ErrorResponse handle(DataIntegrityViolationException ex) {
        log.debug("Conflito de integridade", ex);
        return response(ex, HttpStatus.CONFLICT, "conflict", "A operación entra en conflito co estado actual dos datos");
    }

    // --- 400 / 422: datos no válidos ---

    @ExceptionHandler(ConstraintViolationException.class)
    public ErrorResponse handle(ConstraintViolationException ex) {
        Map<String, String> errors = new TreeMap<>();
        ex.getConstraintViolations().forEach(v -> errors.merge(v.getPropertyPath().toString(), v.getMessage(), ErrorController::join));
        ProblemDetail error = problem(HttpStatus.BAD_REQUEST, "validation", "Os datos enviados non son válidos");
        error.setProperty("errors", errors);
        return ErrorResponse.builder(ex, error).build();
    }

    // La validación de la entidad al hacer flush llega envuelta en la excepción de la transacción.
    @ExceptionHandler(TransactionSystemException.class)
    public ErrorResponse handle(TransactionSystemException ex) {
        if (ex.getRootCause() instanceof ConstraintViolationException violation) {
            return handle(violation);
        }
        return handleUnexpected(ex);
    }

    @ExceptionHandler(JsonPatchFailedException.class)
    public ErrorResponse handle(JsonPatchFailedException ex) {
        return response(ex, HttpStatus.UNPROCESSABLE_CONTENT, "patch-failed", "Non se puido aplicar o parche: " + ex.getMessage());
    }

    // El resultado de un JSON Patch no encaja en el tipo del recurso (texto en un campo numérico...).
    @ExceptionHandler(tools.jackson.core.JacksonException.class)
    public ErrorResponse handle(tools.jackson.core.JacksonException ex) {
        return response(ex, HttpStatus.UNPROCESSABLE_CONTENT, "patch-failed", "O parche produce un recurso con valores non válidos");
    }

    @ExceptionHandler(PropertyReferenceException.class)
    public ErrorResponse handle(PropertyReferenceException ex) {
        return response(ex, HttpStatus.BAD_REQUEST, "bad-request", "Non se pode ordenar polo campo '" + ex.getPropertyName() + "'");
    }

    @ExceptionHandler({InvalidDataAccessApiUsageException.class, IllegalArgumentException.class})
    public ErrorResponse handleBadRequest(RuntimeException ex) {
        log.debug("Petición non válida", ex);
        return response(ex, HttpStatus.BAD_REQUEST, "bad-request", "A petición contén parámetros non válidos");
    }

    // --- 500: cualquier otro error. Se registra con su traza, pero no se devuelve al cliente. ---

    @ExceptionHandler(Exception.class)
    public ErrorResponse handleUnexpected(Exception ex) {
        log.error("Erro non controlado", ex);
        return response(ex, HttpStatus.INTERNAL_SERVER_ERROR, "internal", INTERNAL_ERROR);
    }

    // --- Errores estándar de Spring MVC (los genera la superclase): se traduce el detalle. ---

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> errors.merge(e.getField(), String.valueOf(e.getDefaultMessage()), ErrorController::join));
        ex.getBindingResult().getGlobalErrors().forEach(e -> errors.merge(e.getObjectName(), String.valueOf(e.getDefaultMessage()), ErrorController::join));
        ProblemDetail body = problem(status, "validation", "Os datos enviados non son válidos");
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex, HttpHeaders headers,
                                                                                      HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        ex.getParameterValidationResults().forEach(result -> {
            // Nombre del parámetro tal y como lo envía el cliente (?size=...), no el de Java.
            var param = result.getMethodParameter();
            RequestParam requestParam = param.getParameterAnnotation(RequestParam.class);
            String name = requestParam != null && !requestParam.value().isEmpty() ? requestParam.value() : param.getParameterName();
            result.getResolvableErrors().forEach(error -> errors.merge(name == null ? "param" : name, String.valueOf(error.getDefaultMessage()), ErrorController::join));
        });
        ProblemDetail body = problem(status, "validation", "Os parámetros da petición non son válidos");
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
                                                                     HttpStatusCode statusCode, WebRequest request) {
        if (body == null && ex instanceof ErrorResponse errorResponse) {
            body = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        if (body instanceof ProblemDetail problem && (problem.getType() == null || "about:blank".equals(problem.getType().toString()))) {
            String detail = switch (ex) {
                case HttpMessageNotReadableException e -> "O corpo da petición falta ou non é JSON válido";
                case MethodArgumentTypeMismatchException e -> "O valor do parámetro '" + e.getName() + "' non é válido";
                case MissingServletRequestParameterException e -> "Falta o parámetro '" + e.getParameterName() + "'";
                case MissingRequestHeaderException e -> "Falta a cabeceira '" + e.getHeaderName() + "'";
                case MissingRequestCookieException e -> "Falta a cookie '" + e.getCookieName() + "'";
                case MissingServletRequestPartException e -> "Falta a parte '" + e.getRequestPartName() + "' do formulario";
                case HttpRequestMethodNotSupportedException e -> "O método " + e.getMethod() + " non está permitido neste recurso";
                case HttpMediaTypeNotSupportedException e -> "Tipo de contido non soportado";
                case HttpMediaTypeNotAcceptableException e -> "Non se pode xerar a resposta no formato pedido";
                case MaxUploadSizeExceededException e -> "O ficheiro é demasiado grande";
                case NoResourceFoundException e -> "O recurso solicitado non existe";
                default -> statusCode.is5xxServerError() || problem.getDetail() == null ? genericDetail(statusCode) : problem.getDetail();
            };
            problem.setDetail(detail);
            problem.setType(URI.create("/error/" + switch (statusCode.value()) {
                case 400 -> "bad-request";
                case 401 -> "unauthorized";
                case 403 -> "forbidden";
                case 404 -> "not-found";
                case 405 -> "method-not-allowed";
                case 406 -> "not-acceptable";
                case 409 -> "conflict";
                case 413 -> "too-large";
                case 415 -> "unsupported-media-type";
                case 429 -> "too-many-requests";
                default -> statusCode.is5xxServerError() ? "internal" : "error";
            }));
        }
        if (statusCode.is5xxServerError()) {
            log.error("Erro interno", ex);
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    // Varios errores del mismo campo se muestran juntos, sin repetir.
    private static String join(String first, String second) {
        return first.contains(second) ? first : first + ". " + second;
    }

    private static String genericDetail(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "A petición non é válida";
            case 401 -> "Precisas iniciar sesión";
            case 403 -> "Non tes permiso para realizar esta operación";
            case 404 -> "O recurso solicitado non existe";
            case 409 -> "A operación entra en conflito co estado actual dos datos";
            case 413 -> "A petición é demasiado grande";
            case 415 -> "Tipo de contido non soportado";
            case 429 -> "Demasiados intentos. Téntao de novo máis tarde";
            default -> status.is5xxServerError() ? INTERNAL_ERROR : "Non se puido completar a petición";
        };
    }
}

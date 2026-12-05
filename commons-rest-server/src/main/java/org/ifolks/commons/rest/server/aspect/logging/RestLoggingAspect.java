package org.ifolks.commons.rest.server.aspect.logging;

import java.lang.reflect.Method;
import java.util.Objects;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.AspectJUtils;
import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.server.correlation.RestRequestContextFilter;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Lightweight AOP aspect tracing deserialized {@code @RequestBody} inputs and successful controller
 * outputs in {@code ACCESS_LOG} (enabling {@code @SensitiveData} redaction via {@link AccessLogger}).
 * <p>
 * Exceptions are intentionally allowed to propagate untouched to
 * {@link org.ifolks.commons.rest.server.exception.RestExceptionHandler} (for MVC and domain errors) or
 * outer Servlet/Security filters (for security rejections, whose {@code ACCESS_LOG} completion is
 * guaranteed by {@link RestRequestContextFilter}).
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(2)
public class RestLoggingAspect {

	/**
	 * Request attribute indicating that {@code ACCESS_LOG} {@code REQUEST} has already been emitted for this call.
	 */
	public static final String REQUEST_LOGGED_ATTRIBUTE = RestLoggingAspect.class.getName() + ".REQUEST_LOGGED";

	/**
	 * Request attribute indicating that {@code ACCESS_LOG} {@code RESPONSE} has already been emitted for this call.
	 */
	public static final String RESPONSE_LOGGED_ATTRIBUTE = RestLoggingAspect.class.getName() + ".RESPONSE_LOGGED";

	/**
	 * Request attribute storing the resolved {@code transactionType} so error or filter responses logged
	 * downstream use the exact same identifier.
	 */
	public static final String TRANSACTION_TYPE_ATTRIBUTE = RestLoggingAspect.class.getName() + ".TRANSACTION_TYPE";

	private final AccessLogger accessLogger;
	private boolean traceRequestBody = true;
	private boolean traceResponseBody = true;

	public RestLoggingAspect(AccessLogger accessLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
	}

	public void setTraceRequestBody(boolean traceRequestBody) {
		this.traceRequestBody = traceRequestBody;
	}

	public void setTraceResponseBody(boolean traceResponseBody) {
		this.traceResponseBody = traceResponseBody;
	}

	@Pointcut("@annotation(org.springframework.web.bind.annotation.RequestMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.GetMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PostMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PutMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PatchMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.DeleteMapping)")
	protected void onPointcut() {
	}

	@Around("onPointcut()")
	public Object handleLogging(ProceedingJoinPoint joinPoint) throws Throwable {
		Method method = AspectJUtils.getProxiedMethodImplementation(joinPoint);
		LoggingAspectPointcut pointcutConfig = (method != null)
				? AnnotatedElementUtils.findMergedAnnotation(method, LoggingAspectPointcut.class)
				: null;

		HttpServletRequest request = getCurrentHttpRequest();
		long start = (request != null
				&& request.getAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE) instanceof Long filterStart)
						? filterStart
						: System.currentTimeMillis();
		String transactionType = resolveTransactionType(pointcutConfig, request);

		if (request != null) {
			if (request.getAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE) == null) {
				request.setAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE, start);
			}
			request.setAttribute(TRANSACTION_TYPE_ATTRIBUTE, transactionType);
			request.setAttribute(REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
		}

		Object requestBody = shouldTraceRequestBody(pointcutConfig)
				? extractRequestBody(method, joinPoint.getArgs())
				: null;
		accessLogger.logRequest(transactionType, requestBody);

		Object result = joinPoint.proceed();

		long elapsedTime = Math.max(0L, System.currentTimeMillis() - start);
		HttpStatusCode statusCode = resolveSuccessStatus(method, result);
		Object unwrappedBody = (result instanceof ResponseEntity<?> responseEntity)
				? responseEntity.getBody()
				: result;
		Object responseBody = shouldTraceResponseBody(pointcutConfig) ? unwrappedBody : null;

		String statusValue = String.valueOf(statusCode.value());
		String statusLabel = (statusCode instanceof HttpStatus httpStatus)
				? httpStatus.getReasonPhrase()
				: "OK";

		accessLogger.logResponse(transactionType, responseBody, elapsedTime, statusValue, statusLabel);
		if (request != null) {
			request.setAttribute(RESPONSE_LOGGED_ATTRIBUTE, Boolean.TRUE);
		}
		return result;
	}

	String resolveTransactionType(LoggingAspectPointcut pointcutConfig, HttpServletRequest request) {
		if (pointcutConfig != null && pointcutConfig.value() != null && !pointcutConfig.value().isEmpty()) {
			return pointcutConfig.value();
		}
		if (request != null) {
			return request.getMethod() + " " + request.getRequestURI();
		}
		return RequestChannels.HTTP_REST.name();
	}

	boolean shouldTraceRequestBody(LoggingAspectPointcut pointcutConfig) {
		return traceRequestBody && (pointcutConfig == null || pointcutConfig.traceRequestBody());
	}

	boolean shouldTraceResponseBody(LoggingAspectPointcut pointcutConfig) {
		return traceResponseBody && (pointcutConfig == null || pointcutConfig.traceResponseBody());
	}

	Object extractRequestBody(Method method, Object[] args) {
		if (method == null || args == null || args.length == 0) {
			return null;
		}
		for (int i = 0; i < args.length; i++) {
			MethodParameter parameter = new MethodParameter(method, i);
			if (parameter.hasParameterAnnotation(RequestBody.class)) {
				return args[i];
			}
		}
		return null;
	}

	HttpStatusCode resolveSuccessStatus(Method method, Object result) {
		if (result instanceof ResponseEntity<?> responseEntity) {
			return responseEntity.getStatusCode();
		}
		if (method != null) {
			ResponseStatus responseStatus = AnnotatedElementUtils.findMergedAnnotation(method, ResponseStatus.class);
			if (responseStatus != null) {
				return responseStatus.code();
			}
		}
		return HttpStatus.OK;
	}

	private HttpServletRequest getCurrentHttpRequest() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			return servletAttributes.getRequest();
		}
		return null;
	}
}

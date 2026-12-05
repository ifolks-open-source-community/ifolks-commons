package org.ifolks.commons.rest.client.aspect.logging;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.AspectJUtils;
import org.ifolks.commons.log.aspects.TwoWaysConsumerLoggingInterceptorTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.client.annotations.RestTwoWaysConsumer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;

/**
 * Outbound AOP logging aspect intercepting {@link RestTwoWaysConsumer} methods to record
 * {@code INTERFACE_CALL} and {@code INTERFACE_ANSWER} entries in {@code ACCESS_LOG} on channel
 * {@link RequestChannels#HTTP_REST}.
 * <p>
 * Supports {@link ResponseEntity} unwrapping and 2xx status extraction, clean HTTP status and
 * reason phrase mapping on {@link RestClientResponseException} (without leaking raw downstream error
 * payloads), and named {@link Map} serialization on multi-argument calls while automatically
 * excluding {@link HttpHeaders} arguments.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(2)
public class RestTwoWaysConsumerLoggingAspect extends TwoWaysConsumerLoggingInterceptorTemplate {

	public RestTwoWaysConsumerLoggingAspect() {
		super(RequestChannels.HTTP_REST);
	}

	public RestTwoWaysConsumerLoggingAspect(AccessLogger accessLogger) {
		super(RequestChannels.HTTP_REST, accessLogger);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.rest.client.annotations.RestTwoWaysConsumer)")
	protected void onPointcut() {
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		if (proxiedMethod == null) {
			return RequestChannels.HTTP_REST.name();
		}
		RestTwoWaysConsumer annotation = AnnotatedElementUtils.findMergedAnnotation(proxiedMethod,
				RestTwoWaysConsumer.class);
		return (annotation != null && !annotation.value().isEmpty())
				? annotation.value()
				: RequestChannels.HTTP_REST.name();
	}

	@Override
	protected Object getSentBody(ProceedingJoinPoint joinPoint) {
		Object[] args = joinPoint.getArgs();
		if (args == null || args.length == 0) {
			return null;
		}

		Method method = AspectJUtils.getProxiedMethodImplementation(joinPoint);
		Parameter[] parameters = (method != null) ? method.getParameters() : null;

		Map<String, Object> namedArgs = new LinkedHashMap<>();
		Object singleValue = null;
		int keptCount = 0;

		for (int i = 0; i < args.length; i++) {
			Object arg = args[i];
			if (isIgnoredArgument(arg, parameters, i)) {
				continue;
			}
			String paramName = (parameters != null && i < parameters.length)
					? parameters[i].getName()
					: ("arg" + i);
			namedArgs.put(paramName, arg);
			singleValue = arg;
			keptCount++;
		}

		if (keptCount == 0) {
			return null;
		}
		if (keptCount == 1) {
			return singleValue;
		}
		return namedArgs;
	}

	@Override
	protected Object getReceivedBody(Object proceed) {
		if (proceed instanceof ResponseEntity<?> responseEntity) {
			return responseEntity.getBody();
		}
		return proceed;
	}

	@Override
	protected String resolveSuccessStatus(Method proxiedMethod, Object proceed) {
		if (proceed instanceof ResponseEntity<?> responseEntity) {
			return String.valueOf(responseEntity.getStatusCode().value());
		}
		return "200";
	}

	@Override
	protected String resolveSuccessLabel(Method proxiedMethod, Object proceed, String successStatus) {
		if (proceed instanceof ResponseEntity<?> responseEntity) {
			HttpStatusCode statusCode = responseEntity.getStatusCode();
			if (statusCode instanceof HttpStatus httpStatus) {
				return httpStatus.getReasonPhrase();
			}
			HttpStatus resolved = HttpStatus.resolve(statusCode.value());
			if (resolved != null) {
				return resolved.getReasonPhrase();
			}
		}
		return "OK";
	}

	@Override
	protected String resolveErrorStatus(Exception e) {
		if (e instanceof RestClientResponseException rce) {
			return String.valueOf(rce.getStatusCode().value());
		}
		return super.resolveErrorStatus(e);
	}

	@Override
	protected String resolveErrorLabel(Exception e, String errorStatus) {
		if (e instanceof RestClientResponseException rce) {
			String statusText = rce.getStatusText();
			if (statusText != null && !statusText.isBlank()) {
				return statusText.trim();
			}
			HttpStatus resolved = HttpStatus.resolve(rce.getStatusCode().value());
			return (resolved != null) ? resolved.getReasonPhrase() : errorStatus;
		}
		String message = e.getMessage();
		return (message != null && !message.isBlank()) ? message : e.getClass().getSimpleName();
	}

	private static boolean isIgnoredArgument(Object arg, Parameter[] parameters, int index) {
		if (arg instanceof HttpHeaders) {
			return true;
		}
		if (parameters != null && index < parameters.length) {
			return HttpHeaders.class.isAssignableFrom(parameters[index].getType());
		}
		return false;
	}
}

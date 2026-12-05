package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;
import java.util.Objects;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;

public abstract class LoggingAspectTemplate {

	protected AccessLogger accessLogger;
	protected ErrorLogger errorLogger;

	private boolean traceRequestBody = true;
	private boolean traceResponseBody = true;

	public LoggingAspectTemplate() {
	}

	protected LoggingAspectTemplate(AccessLogger accessLogger, ErrorLogger errorLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
		this.errorLogger = Objects.requireNonNull(errorLogger, "errorLogger must not be null");
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
	}

	public void setErrorLogger(ErrorLogger errorLogger) {
		this.errorLogger = errorLogger;
	}

	public void setTraceRequestBody(boolean traceRequestBody) {
		this.traceRequestBody = traceRequestBody;
	}

	public void setTraceResponseBody(boolean traceResponseBody) {
		this.traceResponseBody = traceResponseBody;
	}

	@Around("onPointcut()")
	public Object handleLogging(ProceedingJoinPoint joinPoint) throws Throwable {

		long start = System.currentTimeMillis();

		Method proxiedMethod = AspectJUtils.getProxiedMethodImplementation(joinPoint);

		String transactionType = getTransactionType(proxiedMethod);

		Object body = null;
		if (traceRequestBody(proxiedMethod)) {
			body = getRequestBody(joinPoint);
		}

		accessLogger.logRequest(transactionType, body);

		long elapsedTime;

		try {
			Object proceed = joinPoint.proceed();
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);

			Object responseBody = null;
			if (traceResponseBody(proxiedMethod)) {
				responseBody = getResponseBody(proceed);
			}

			accessLogger.logResponse(transactionType, responseBody, elapsedTime, "200", "OK");

			return proceed;

		} catch (ApplicationException e) {
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);
			accessLogger.logResponse(transactionType, null, elapsedTime, e.getHttpErrorCode(), e.getMessage());
			errorLogger.logApplicationException(e);
			throw e;
		} catch (Exception e) {
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);
			if (isAccessDeniedException(e)) {
				accessLogger.logResponse(transactionType, null, elapsedTime, "403", "access.denied");
				errorLogger.logException(e, "403", "access.denied");
			} else if (isAuthenticationException(e)) {
				accessLogger.logResponse(transactionType, null, elapsedTime, "401", "unauthorized");
				errorLogger.logException(e, "401", "unauthorized");
			} else {
				accessLogger.logResponse(transactionType, null, elapsedTime, "500", e.getMessage());
				errorLogger.logException(e);
			}
			throw e;
		}
	}

	protected boolean isAccessDeniedException(Throwable e) {
		if (e == null) {
			return false;
		}
		Class<?> clazz = e.getClass();
		while (clazz != null && clazz != Object.class) {
			String name = clazz.getName();
			if ("org.springframework.security.access.AccessDeniedException".equals(name)
					|| "org.springframework.security.authorization.AuthorizationDeniedException".equals(name)) {
				return true;
			}
			clazz = clazz.getSuperclass();
		}
		return false;
	}

	protected boolean isAuthenticationException(Throwable e) {
		if (e == null) {
			return false;
		}
		Class<?> clazz = e.getClass();
		while (clazz != null && clazz != Object.class) {
			String name = clazz.getName();
			if ("org.springframework.security.core.AuthenticationException".equals(name)) {
				return true;
			}
			clazz = clazz.getSuperclass();
		}
		return false;
	}

	protected Object getResponseBody(Object proceed) {
		return proceed;
	}

	protected abstract void onPointcut();

	protected Object getRequestBody(ProceedingJoinPoint joinPoint) {
		Object[] args = joinPoint.getArgs();
		if (args == null || args.length == 0) {
			return null;
		}
		return args.length == 1 ? args[0] : args;
	}

	protected boolean traceRequestBody(Method proxiedMethod) {
		boolean result = traceRequestBody;

		if (result && proxiedMethod != null && proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
			result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).traceRequestBody();
		}

		return result;
	}

	protected boolean traceResponseBody(Method proxiedMethod) {
		boolean result = traceResponseBody;

		if (result && proxiedMethod != null && proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
			result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).traceResponseBody();
		}

		return result;
	}

	private String getTransactionType(Method proxiedMethod) {
		String result = null;
		if (proxiedMethod != null && proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
			result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).value();
		}

		if (result == null || result.isEmpty()) {
			return getFallbackTransactionType(proxiedMethod);
		}
		return result;
	}

	protected abstract String getFallbackTransactionType(Method proxiedMethod);
}

package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.ifolks.commons.aop.AspectJUtils;
import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;


public abstract class LoggingAspectTemplate {
	
	protected AccessLogger accessLogger;
	protected ErrorLogger errorLogger;
	
	private boolean traceRequestBody = true;
	private boolean traceResponseBody = true;
	
	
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
			elapsedTime = System.currentTimeMillis() - start;
			
			Object responseBody = null;
			if (traceResponseBody(proxiedMethod)) {
				responseBody = getResponseBody(proceed);
			}
			
			accessLogger.logResponse(transactionType, responseBody, elapsedTime, "200", "OK");
			
			return proceed;

		} catch (ApplicationException e) {
			elapsedTime = System.currentTimeMillis() - start;
			accessLogger.logResponse(transactionType, null, elapsedTime, e.getHttpErrorCode(), e.getMessage());
			errorLogger.logApplicationException(e);
			onExceptionLogged(e);
			throw e;
		} catch (Exception e) {
			elapsedTime = System.currentTimeMillis() - start;
			String status = resolveExceptionHttpStatus(e);
			String label = resolveExceptionLabel(e, status);
			accessLogger.logResponse(transactionType, null, elapsedTime, status, label);
			if ("500".equals(status)) {
				errorLogger.logException(e);
			} else {
				errorLogger.logException(e, status, label);
			}
			onExceptionLogged(e);
			throw e;
		}
	}

	protected String resolveExceptionHttpStatus(Exception e) {
		if (isAccessDeniedException(e)) {
			return "403";
		} else if (isAuthenticationException(e)) {
			return "401";
		}
		return "500";
	}

	protected String resolveExceptionLabel(Exception e, String status) {
		if ("403".equals(status)) {
			return "access.denied";
		} else if ("401".equals(status)) {
			return "unauthorized";
		}
		return e.getMessage();
	}

	protected void onExceptionLogged(Exception e) {
		// Extension hook for transport-specific subclasses (e.g. REST)
	}
	
	protected boolean isAccessDeniedException(Throwable e) {
		if (e == null) return false;
		Class<?> clazz = e.getClass();
		while (clazz != null && clazz != Object.class) {
			String name = clazz.getName();
			if ("org.springframework.security.access.AccessDeniedException".equals(name) ||
				"org.springframework.security.authorization.AuthorizationDeniedException".equals(name)) {
				return true;
			}
			clazz = clazz.getSuperclass();
		}
		return false;
	}

	protected boolean isAuthenticationException(Throwable e) {
		if (e == null) return false;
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
		
		if (result) {
			if (proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
				result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).traceRequestBody();
			}
		}
		
		return result;
	}
	
	
	protected boolean traceResponseBody(Method proxiedMethod) {
		boolean result = traceResponseBody;
		
		if (result) {
			if (proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
				result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).traceResponseBody();
			}
		}
		
		return result;
	}
	
	
	private String getTransactionType(Method proxiedMethod) {
		
		String result = null;
		if (proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
			result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).value();
		}
		
		if (result == null || result.isEmpty()) {
			return getFallbackTransactionType(proxiedMethod);
		}
		return result;
	}	

	protected abstract String getFallbackTransactionType(Method proxiedMethod);
}

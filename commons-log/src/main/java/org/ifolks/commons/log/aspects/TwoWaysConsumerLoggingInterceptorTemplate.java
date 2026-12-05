package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Objects;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.log.aspects.annotations.ClientLoggingInterceptorPointcut;
import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;

public abstract class TwoWaysConsumerLoggingInterceptorTemplate {

	private final RequestChannels interfaceChannel;

	protected AccessLogger accessLogger;

	private boolean traceSentBody = true;
	private boolean traceReceivedBody = false;

	public TwoWaysConsumerLoggingInterceptorTemplate(RequestChannels interfaceChannel) {
		this.interfaceChannel = Objects.requireNonNull(interfaceChannel, "interfaceChannel must not be null");
	}

	protected TwoWaysConsumerLoggingInterceptorTemplate(RequestChannels interfaceChannel, AccessLogger accessLogger) {
		this.interfaceChannel = Objects.requireNonNull(interfaceChannel, "interfaceChannel must not be null");
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
	}

	public void setTraceSentBody(boolean traceSentBody) {
		this.traceSentBody = traceSentBody;
	}

	public void setTraceReceivedBody(boolean traceReceivedBody) {
		this.traceReceivedBody = traceReceivedBody;
	}

	@Around("onPointcut()")
	public Object handleLogging(ProceedingJoinPoint joinPoint) throws Throwable {

		long start = System.currentTimeMillis();

		Method proxiedMethod = AspectJUtils.getProxiedMethodImplementation(joinPoint);

		String transactionType = getTransactionType(proxiedMethod);

		Object body = null;
		if (traceSentBody(proxiedMethod)) {
			body = getSentBody(joinPoint);
		}

		accessLogger.logInterfaceCall(transactionType, interfaceChannel, body);

		long elapsedTime;
		Object responseBody = null;

		try {
			Object proceed = joinPoint.proceed();
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);

			if (traceReceivedBody(proxiedMethod)) {
				responseBody = getReceivedBody(proceed);
			}

			String successStatus = resolveSuccessStatus(proxiedMethod, proceed);
			String successLabel = resolveSuccessLabel(proxiedMethod, proceed, successStatus);
			accessLogger.logInterfaceAnswer(transactionType, interfaceChannel, responseBody, elapsedTime,
					successStatus, successLabel);

			return proceed;

		} catch (ApplicationException e) {
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);
			accessLogger.logInterfaceAnswer(transactionType, interfaceChannel, responseBody, elapsedTime,
					e.getHttpErrorCode(), e.getMessage());
			throw e;
		} catch (Exception e) {
			elapsedTime = Math.max(0L, System.currentTimeMillis() - start);
			String errorStatus = resolveErrorStatus(e);
			String errorLabel = resolveErrorLabel(e, errorStatus);
			accessLogger.logInterfaceAnswer(transactionType, interfaceChannel, responseBody, elapsedTime,
					errorStatus, errorLabel);
			throw e;
		}
	}

	protected String resolveSuccessStatus(Method proxiedMethod, Object proceed) {
		return "200";
	}

	protected String resolveSuccessLabel(Method proxiedMethod, Object proceed, String successStatus) {
		return "OK";
	}

	protected String resolveErrorStatus(Exception e) {
		return "500";
	}

	protected String resolveErrorLabel(Exception e, String errorStatus) {
		return e.getMessage();
	}

	protected Object getReceivedBody(Object proceed) {
		return proceed;
	}

	protected abstract void onPointcut();

	protected Object getSentBody(ProceedingJoinPoint joinPoint) {
		return OutboundArgumentExtractor.extractSentBody(joinPoint, this::isIgnoredArgument);
	}

	protected boolean isIgnoredArgument(Object arg, Parameter[] parameters, int index) {
		return false;
	}

	protected boolean traceSentBody(Method proxiedMethod) {
		boolean result = traceSentBody;

		if (result && proxiedMethod != null && proxiedMethod.isAnnotationPresent(ClientLoggingInterceptorPointcut.class)) {
			result = proxiedMethod.getAnnotation(ClientLoggingInterceptorPointcut.class).traceSentBody();
		}

		return result;
	}

	protected boolean traceReceivedBody(Method proxiedMethod) {
		boolean result = traceReceivedBody;

		if (result && proxiedMethod != null && proxiedMethod.isAnnotationPresent(ClientLoggingInterceptorPointcut.class)) {
			result = proxiedMethod.getAnnotation(ClientLoggingInterceptorPointcut.class).traceReceivedBody();
		}

		return result;
	}

	private String getTransactionType(Method proxiedMethod) {
		String result = null;
		if (proxiedMethod != null && proxiedMethod.isAnnotationPresent(ClientLoggingInterceptorPointcut.class)) {
			result = proxiedMethod.getAnnotation(ClientLoggingInterceptorPointcut.class).value();
		}
		if ((result == null || result.isEmpty()) && proxiedMethod != null
				&& proxiedMethod.isAnnotationPresent(LoggingAspectPointcut.class)) {
			result = proxiedMethod.getAnnotation(LoggingAspectPointcut.class).value();
		}

		if (result == null || result.isEmpty()) {
			return getFallbackTransactionType(proxiedMethod);
		}
		return result;
	}

	protected abstract String getFallbackTransactionType(Method proxiedMethod);
}

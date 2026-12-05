package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Objects;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.ifolks.commons.log.aspects.annotations.ClientLoggingInterceptorPointcut;
import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;

public abstract class OneWayPublisherLoggingInterceptorTemplate {

	private final RequestChannels interfaceChannel;

	protected AccessLogger accessLogger;

	private boolean traceSentBody = true;

	public OneWayPublisherLoggingInterceptorTemplate(RequestChannels interfaceChannel) {
		this.interfaceChannel = Objects.requireNonNull(interfaceChannel, "interfaceChannel must not be null");
	}

	protected OneWayPublisherLoggingInterceptorTemplate(RequestChannels interfaceChannel, AccessLogger accessLogger) {
		this.interfaceChannel = Objects.requireNonNull(interfaceChannel, "interfaceChannel must not be null");
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
	}

	public void setTraceSentBody(boolean traceSentBody) {
		this.traceSentBody = traceSentBody;
	}

	@Around("onPointcut()")
	public Object handleLogging(ProceedingJoinPoint joinPoint) throws Throwable {

		Method proxiedMethod = AspectJUtils.getProxiedMethodImplementation(joinPoint);

		String transactionType = getTransactionType(proxiedMethod);

		Object body = null;
		if (traceSentBody(proxiedMethod)) {
			body = getSentBody(joinPoint);
		}

		Object proceed = joinPoint.proceed();

		accessLogger.logInterfaceCall(transactionType, interfaceChannel, body);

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

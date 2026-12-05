package org.ifolks.commons.soap.client.aspect.logging;

import java.lang.reflect.Method;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.OneWayPublisherLoggingInterceptorTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.soap.client.annotations.SoapOneWayPublisher;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;

/**
 * Outbound AOP logging aspect intercepting {@link SoapOneWayPublisher} methods to record
 * {@code INTERFACE_CALL} entries in {@code ACCESS_LOG} on channel {@link RequestChannels#JMS_SOAP}.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(2)
public class SoapOneWayPublisherLoggingAspect extends OneWayPublisherLoggingInterceptorTemplate {

	public SoapOneWayPublisherLoggingAspect() {
		super(RequestChannels.JMS_SOAP);
	}

	public SoapOneWayPublisherLoggingAspect(AccessLogger accessLogger) {
		super(RequestChannels.JMS_SOAP, accessLogger);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.soap.client.annotations.SoapOneWayPublisher)")
	protected void onPointcut() {
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		if (proxiedMethod == null) {
			return RequestChannels.JMS_SOAP.name();
		}
		SoapOneWayPublisher annotation = AnnotatedElementUtils.findMergedAnnotation(proxiedMethod,
				SoapOneWayPublisher.class);
		return (annotation != null && !annotation.value().isEmpty())
				? annotation.value()
				: RequestChannels.JMS_SOAP.name();
	}
}

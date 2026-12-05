package org.ifolks.commons.soap.server.aspect.correlation;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.RequestContextAspectTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.springframework.core.annotation.Order;

/**
 * Binds {@code transactionId} and {@code correlationId} in {@link RequestContext} for inbound one-way SOAP subscribers.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(0)
public class SoapOneWaySubscriberContextAspect extends RequestContextAspectTemplate {

	public SoapOneWaySubscriberContextAspect() {
		super(RequestChannels.JMS_SOAP);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.soap.server.annotations.SoapOneWaySubscriber)")
	protected void onPointcut() {
	}

	@Override
	protected String getCorrelationId(JoinPoint joinPoint) {
		return null;
	}
}

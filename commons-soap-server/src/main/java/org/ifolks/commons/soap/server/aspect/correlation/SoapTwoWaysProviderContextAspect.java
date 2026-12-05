package org.ifolks.commons.soap.server.aspect.correlation;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.RequestContextAspectTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.springframework.core.annotation.Order;

/**
 * Binds {@code transactionId} and {@code correlationId} in {@link RequestContext} for inbound two-way SOAP providers.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(0)
public class SoapTwoWaysProviderContextAspect extends RequestContextAspectTemplate {

	public SoapTwoWaysProviderContextAspect() {
		super(RequestChannels.HTTP_SOAP);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.soap.server.annotations.SoapTwoWaysProvider)")
	protected void onPointcut() {
	}

	@Override
	protected String getCorrelationId(JoinPoint joinPoint) {
		return null;
	}
}

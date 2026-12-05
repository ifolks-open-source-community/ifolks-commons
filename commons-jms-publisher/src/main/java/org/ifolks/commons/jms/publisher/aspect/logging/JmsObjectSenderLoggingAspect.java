package org.ifolks.commons.jms.publisher.aspect.logging;

import java.lang.reflect.Method;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.jms.publisher.annotations.JmsObjectSender;
import org.ifolks.commons.log.aspects.OneWayPublisherLoggingInterceptorTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;

@Aspect
@Order(2)
public class JmsObjectSenderLoggingAspect extends OneWayPublisherLoggingInterceptorTemplate {

	public JmsObjectSenderLoggingAspect() {
		super(RequestChannels.JMS);
	}

	public JmsObjectSenderLoggingAspect(AccessLogger accessLogger) {
		super(RequestChannels.JMS, accessLogger);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.jms.publisher.annotations.JmsObjectSender)")
	protected void onPointcut() {
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		if (proxiedMethod == null) {
			return RequestChannels.JMS.name();
		}
		JmsObjectSender annotation = AnnotatedElementUtils.findMergedAnnotation(proxiedMethod, JmsObjectSender.class);
		return (annotation != null && !annotation.destination().isEmpty())
				? annotation.destination()
				: RequestChannels.JMS.name();
	}
}

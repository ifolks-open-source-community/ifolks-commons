package org.ifolks.commons.soap.client.aspect.logging;

import java.lang.reflect.Method;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.TwoWaysConsumerLoggingInterceptorTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.soap.client.annotations.SoapTwoWaysConsumer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;

@Aspect
@Order(2)
public class SoapTwoWaysConsumerLoggingAspect extends TwoWaysConsumerLoggingInterceptorTemplate {

	public SoapTwoWaysConsumerLoggingAspect() {
		super(RequestChannels.HTTP_SOAP);
	}

	public SoapTwoWaysConsumerLoggingAspect(AccessLogger accessLogger) {
		super(RequestChannels.HTTP_SOAP, accessLogger);
	}

	@Override
	@Pointcut("@annotation(org.ifolks.commons.soap.client.annotations.SoapTwoWaysConsumer)")
	protected void onPointcut() {
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		if (proxiedMethod == null) {
			return RequestChannels.HTTP_SOAP.name();
		}
		SoapTwoWaysConsumer annotation = AnnotatedElementUtils.findMergedAnnotation(proxiedMethod,
				SoapTwoWaysConsumer.class);
		return (annotation != null && !annotation.value().isEmpty())
				? annotation.value()
				: RequestChannels.HTTP_SOAP.name();
	}
}

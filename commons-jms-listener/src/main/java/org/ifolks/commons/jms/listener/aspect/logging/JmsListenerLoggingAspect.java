package org.ifolks.commons.jms.listener.aspect.logging;

import java.lang.reflect.Method;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.jms.listener.reader.MessageReader;
import org.ifolks.commons.log.aspects.LoggingAspectTemplate;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.jms.annotation.JmsListener;

/**
 * Logging aspect tracing inbound {@code @JmsListener} messages and failures in {@code ACCESS_LOG} and {@code ERROR_LOG}.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(2)
public class JmsListenerLoggingAspect extends LoggingAspectTemplate {

	private static final Logger logger = LoggerFactory.getLogger(AccessLogger.class);

	public JmsListenerLoggingAspect() {
		super();
	}

	public JmsListenerLoggingAspect(AccessLogger accessLogger, ErrorLogger errorLogger) {
		super(accessLogger, errorLogger);
	}

	@Override
	protected Object getRequestBody(ProceedingJoinPoint joinPoint) {
		Object[] args = joinPoint.getArgs();

		try {
			for (Object arg : args) {
				if (MessageReader.isMessage(arg)) {
					return MessageReader.getMessageContent((jakarta.jms.Message) arg);
				}
			}
			logger.warn("could not get message content due to missing message argument");
			return null;

		} catch (Exception e) {
			logger.error("could not get message content : " + e.getMessage(), e);
			return null;
		}
	}

	@Override
	protected Object getResponseBody(Object proceed) {
		return null;
	}

	@Override
	@Pointcut("@annotation(org.springframework.jms.annotation.JmsListener)")
	protected void onPointcut() {
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		return proxiedMethod.getAnnotation(JmsListener.class).destination();
	}
}

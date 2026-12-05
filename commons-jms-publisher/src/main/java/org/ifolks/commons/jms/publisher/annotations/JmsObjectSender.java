package org.ifolks.commons.jms.publisher.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an outbound JMS object publisher method for {@code ACCESS_LOG} tracing.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface JmsObjectSender {

	/**
	 * Target JMS destination / interface name.
	 */
	String destination();
}

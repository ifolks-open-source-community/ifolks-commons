package org.ifolks.commons.soap.client.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an outbound one-way SOAP publisher method (e.g., SOAP over JMS event publication)
 * for {@code ACCESS_LOG} {@code INTERFACE_CALL} tracing on channel {@code JMS_SOAP}.
 *
 * @author Nicolas Thibault
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface SoapOneWayPublisher {

	/**
	 * Name of the outbound one-way SOAP channel/event operation.
	 */
	String value();
}

package org.ifolks.commons.rest.client.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an outbound two-way HTTP/REST client method so {@code ACCESS_LOG} records its
 * {@code INTERFACE_CALL} and {@code INTERFACE_ANSWER} stages.
 *
 * @author Nicolas Thibault
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface RestTwoWaysConsumer {

	/**
	 * Logical name of the outbound REST operation or downstream endpoint (e.g. {@code "PARTNER_GET_ACCOUNT"}).
	 */
	String value();
}

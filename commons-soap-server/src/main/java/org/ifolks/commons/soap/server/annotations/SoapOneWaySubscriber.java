package org.ifolks.commons.soap.server.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface SoapOneWaySubscriber {

	/**
	 * Name of the inbound one-way SOAP channel/operation.
	 */
	String value();
}

package org.ifolks.commons.soap.client.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface SoapTwoWaysConsumer {

	/**
	 * Name of the outbound two-way SOAP operation/interface.
	 */
	String value();
}

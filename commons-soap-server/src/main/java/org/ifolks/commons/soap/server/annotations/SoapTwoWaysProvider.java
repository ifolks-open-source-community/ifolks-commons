package org.ifolks.commons.soap.server.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(value = ElementType.METHOD)
public @interface SoapTwoWaysProvider {

	/**
	 * Name of the exposed two-way SOAP operation.
	 */
	String value();
}

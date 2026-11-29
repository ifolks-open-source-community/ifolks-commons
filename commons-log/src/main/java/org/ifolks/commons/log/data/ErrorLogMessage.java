package org.ifolks.commons.log.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

@JsonInclude(Include.NON_NULL)
public record ErrorLogMessage(
	String errorStatus,
	String errorLabel,
	String errorTrace
) {}

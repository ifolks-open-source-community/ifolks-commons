package org.ifolks.commons.log.logger;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.log.data.ErrorLogMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.json.JsonMapper;

public class ErrorLogger {

	private static final Logger logger = LoggerFactory.getLogger("ERROR_LOG");
	private static final Logger classLogger = LoggerFactory.getLogger(ErrorLogger.class);

	private JsonMapper jsonMapper;
	private boolean printErrorStackInRootLogger = false;

	public void setPrintErrorStackInRootLogger(boolean printErrorStackInRootLogger) {
		this.printErrorStackInRootLogger = printErrorStackInRootLogger;
	}

	public void setJsonMapper(JsonMapper jsonMapper) {
		this.jsonMapper = jsonMapper;
	}

	public ErrorLogger() {
		this.jsonMapper = JsonMapperFactory.createDefaultJsonMapper();
	}

	public ErrorLogger(JsonMapper jsonMapper) {
		this(jsonMapper, false);
	}

	public ErrorLogger(JsonMapper jsonMapper, boolean printErrorStackInRootLogger) {
		super();
		this.jsonMapper = jsonMapper;
		this.printErrorStackInRootLogger = printErrorStackInRootLogger;
	}

	/**
	 * Logs a domain {@link ApplicationException}: 4xx errors are logged at {@code WARN} without
	 * stack traces, while 5xx errors are logged at {@code ERROR} with full stack traces.
	 */
	public void logApplicationException(ApplicationException e) {
		logErrorEntry(e, e.getHttpErrorCode(), e.getMessage(), "application exception");
	}

	/**
	 * Logs an unexpected technical exception as HTTP 500 at {@code ERROR} level with full stack trace.
	 */
	public void logException(Exception e) {
		logErrorEntry(e, "500", e.getMessage(), "exception");
	}

	/**
	 * Logs an exception with an explicit HTTP status and label: 4xx errors are logged at {@code WARN}
	 * without stack traces, while 5xx / unknown errors are logged at {@code ERROR} with full stack traces.
	 */
	public void logException(Exception e, String status, String label) {
		logErrorEntry(e, status, label, "exception");
	}

	private void logErrorEntry(Throwable e, String status, String label, String failureContext) {
		String resolvedStatus = (status != null && !status.isBlank()) ? status.trim() : "500";
		boolean clientError = isClientError(resolvedStatus);
		String errorTrace = clientError ? null : formatStackTrace(e);

		ErrorLogMessage errorLogMessage = new ErrorLogMessage(resolvedStatus, label, errorTrace);

		try {
			String serialized = jsonMapper.writeValueAsString(errorLogMessage);
			if (clientError) {
				logger.warn(serialized);
			} else {
				logger.error(serialized);
				if (printErrorStackInRootLogger) {
					classLogger.error(label, e);
				}
			}
		} catch (Exception ex) {
			classLogger.error("failed to log " + failureContext + " : " + ex.getMessage(), ex);
		}
	}

	private static boolean isClientError(String status) {
		try {
			int code = Integer.parseInt(status);
			return code >= 400 && code < 500;
		} catch (NumberFormatException ex) {
			return false;
		}
	}

	private static String formatStackTrace(Throwable e) {
		StringWriter stringWriter = new StringWriter();
		PrintWriter printWriter = new PrintWriter(stringWriter);
		e.printStackTrace(printWriter);
		return stringWriter.toString();
	}
}

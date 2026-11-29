package org.ifolks.commons.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class ErrorLoggerTest {

	private ErrorLogger errorLogger;
	private Logger errorLogLogger;
	private Logger rootClassLogger;
	private ListAppender<ILoggingEvent> listAppender;
	private ListAppender<ILoggingEvent> rootClassAppender;
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	@BeforeEach
	public void setUp() {
		errorLogger = new ErrorLogger();

		errorLogLogger = (Logger) LoggerFactory.getLogger("ERROR_LOG");
		listAppender = new ListAppender<>();
		listAppender.start();
		errorLogLogger.addAppender(listAppender);

		rootClassLogger = (Logger) LoggerFactory.getLogger(ErrorLogger.class);
		rootClassAppender = new ListAppender<>();
		rootClassAppender.start();
		rootClassLogger.addAppender(rootClassAppender);
	}

	@AfterEach
	public void tearDown() {
		errorLogLogger.detachAppender(listAppender);
		rootClassLogger.detachAppender(rootClassAppender);
	}

	@Test
	public void testLog5xxApplicationExceptionLogsErrorWithStackTrace() throws Exception {
		errorLogger.setPrintErrorStackInRootLogger(true);
		TechnicalError rootCause = new TechnicalError("root cause");
		TechnicalError error = new TechnicalError("error", rootCause);

		errorLogger.logApplicationException(error);

		List<ILoggingEvent> logs = listAppender.list;
		assertEquals(1, logs.size());
		assertEquals(Level.ERROR, logs.get(0).getLevel());

		JsonNode node = jsonMapper.readTree(logs.get(0).getFormattedMessage());
		assertEquals("500", node.get("errorStatus").asString());
		assertEquals("error", node.get("errorLabel").asString());
		assertNotNull(node.get("errorTrace"));
		assertTrue(node.get("errorTrace").asString().contains("root cause"));

		assertEquals(1, rootClassAppender.list.size());
		assertEquals(Level.ERROR, rootClassAppender.list.get(0).getLevel());
		assertNotNull(rootClassAppender.list.get(0).getThrowableProxy());
	}

	@Test
	public void testLog4xxApplicationExceptionLogsWarnWithoutStackTrace() throws Exception {
		errorLogger.setPrintErrorStackInRootLogger(true);
		ResourceNotFoundException notFound = new ResourceNotFoundException("country.not.found");

		errorLogger.logApplicationException(notFound);

		List<ILoggingEvent> logs = listAppender.list;
		assertEquals(1, logs.size());
		assertEquals(Level.WARN, logs.get(0).getLevel());

		JsonNode node = jsonMapper.readTree(logs.get(0).getFormattedMessage());
		assertEquals("404", node.get("errorStatus").asString());
		assertEquals("country.not.found", node.get("errorLabel").asString());
		assertFalse(node.has("errorTrace"), "4xx application exceptions must omit errorTrace");

		assertTrue(rootClassAppender.list.isEmpty(), "4xx client rejections must not print stack traces in root logger");
	}

	@Test
	public void testLogExceptionDefaultsTo500ErrorWithStackTrace() throws Exception {
		IllegalArgumentException ex = new IllegalArgumentException("Invalid argument provided");

		errorLogger.logException(ex);

		List<ILoggingEvent> logs = listAppender.list;
		assertEquals(1, logs.size());
		assertEquals(Level.ERROR, logs.get(0).getLevel());

		JsonNode node = jsonMapper.readTree(logs.get(0).getFormattedMessage());
		assertEquals("500", node.get("errorStatus").asString());
		assertEquals("Invalid argument provided", node.get("errorLabel").asString());
		assertTrue(node.get("errorTrace").asString().contains("IllegalArgumentException"));
	}

	@Test
	public void testLogExceptionWith4xxCustomStatusLogsWarnWithoutStackTrace() throws Exception {
		errorLogger.setPrintErrorStackInRootLogger(true);
		IllegalStateException ex = new IllegalStateException("State error");

		errorLogger.logException(ex, "409", "CONFLICT_STATE");

		List<ILoggingEvent> logs = listAppender.list;
		assertEquals(1, logs.size());
		assertEquals(Level.WARN, logs.get(0).getLevel());

		JsonNode node = jsonMapper.readTree(logs.get(0).getFormattedMessage());
		assertEquals("409", node.get("errorStatus").asString());
		assertEquals("CONFLICT_STATE", node.get("errorLabel").asString());
		assertFalse(node.has("errorTrace"), "4xx exceptions must omit errorTrace");
		assertTrue(rootClassAppender.list.isEmpty());
	}

	@Test
	public void testLogExceptionWith5xxCustomStatusLogsErrorWithStackTrace() throws Exception {
		IllegalStateException ex = new IllegalStateException("Upstream unavailable");

		errorLogger.logException(ex, "503", "SERVICE_UNAVAILABLE");

		List<ILoggingEvent> logs = listAppender.list;
		assertEquals(1, logs.size());
		assertEquals(Level.ERROR, logs.get(0).getLevel());

		JsonNode node = jsonMapper.readTree(logs.get(0).getFormattedMessage());
		assertEquals("503", node.get("errorStatus").asString());
		assertEquals("SERVICE_UNAVAILABLE", node.get("errorLabel").asString());
		assertNotNull(node.get("errorTrace"));
		assertTrue(node.get("errorTrace").asString().contains("IllegalStateException"));
	}
}

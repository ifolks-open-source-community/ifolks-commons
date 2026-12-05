package org.ifolks.commons.rest.server.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.api.exception.repository.ObjectNotFoundException;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.api.exception.state.InvalidStateException;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.server.aspect.logging.RestLoggingAspect;
import org.ifolks.commons.rest.server.correlation.RestRequestContextFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import tools.jackson.databind.json.JsonMapper;

public class RestExceptionHandlerTest {

	public record ItemPayload(String name) {
	}

	static class UnprocessableDomainException extends ApplicationException {
		private static final long serialVersionUID = 1L;

		UnprocessableDomainException(String message) {
			super(message);
		}

		@Override
		public String getHttpErrorCode() {
			return "422";
		}
	}

	static class CustomOAuth2ProtocolException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		CustomOAuth2ProtocolException(String message) {
			super(message);
		}
	}

	@RestController
	public static class TestRestController {

		@PostMapping(path = "/api/items", consumes = MediaType.APPLICATION_JSON_VALUE)
		public ResponseEntity<ItemPayload> create(@RequestBody ItemPayload payload) {
			return ResponseEntity.status(HttpStatus.CREATED).body(payload);
		}

		@GetMapping("/api/items/{id}")
		public ItemPayload getById(
				@PathVariable("id") Long id,
				@RequestParam("mode") String mode,
				@RequestHeader("X-Tenant") String tenant) throws NoResourceFoundException {
			return switch (mode) {
				case "object-not-found" -> throw new ObjectNotFoundException("item.object.missing");
				case "resource-not-found" -> throw new ResourceNotFoundException("item.resource.missing");
				case "invalid-state" -> throw new InvalidStateException("item.invalid.state");
				case "unprocessable" -> throw new UnprocessableDomainException("item.unprocessable");
				case "app-500" -> throw new TestException("item.app.error");
				case "constraint" -> throw new ConstraintViolationException("invalid", Collections.emptySet());
				case "duplicate-key" -> throw new DataIntegrityViolationException("duplicate key value violates unique constraint uc_region");
				case "optimistic-lock" -> throw new OptimisticLockingFailureException("Row was updated by another transaction");
				case "auth-401" -> throw new BadCredentialsException("expired jwt");
				case "denied-403" -> throw new AccessDeniedException("forbidden");
				case "authz-403" -> throw new AuthorizationDeniedException("method security denied");
				case "oauth2-rfc6749" -> throw new CustomOAuth2ProtocolException("authorization.code.expired");
				case "no-resource" -> throw new NoResourceFoundException(HttpMethod.GET, "/api/unknown", "api/unknown");
				case "boom" -> throw new RuntimeException("internal SQL failure");
				default -> new ItemPayload(tenant + ":" + id);
			};
		}
	}

	@RestControllerAdvice(assignableTypes = TestRestController.class)
	@Order(Ordered.HIGHEST_PRECEDENCE)
	public static class CustomProtocolExceptionAdvice {

		private final RestExceptionHandler restExceptionHandler;

		public CustomProtocolExceptionAdvice(RestExceptionHandler restExceptionHandler) {
			this.restExceptionHandler = restExceptionHandler;
		}

		@ExceptionHandler(CustomOAuth2ProtocolException.class)
		public ResponseEntity<Map<String, String>> handleProtocolError(CustomOAuth2ProtocolException ex, WebRequest request) {
			restExceptionHandler.logHandledException(ex, HttpStatus.BAD_REQUEST, ex.getMessage(), request);
			return ResponseEntity.badRequest()
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("error", "invalid_grant", "error_description", ex.getMessage()));
		}
	}

	/**
	 * Simulates Spring Security's {@code ExceptionTranslationFilter} sitting outside {@code DispatcherServlet}
	 * and inside {@link RestRequestContextFilter}.
	 */
	static class SimulatedSecurityExceptionTranslationFilter extends OncePerRequestFilter {
		@Override
		protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
				throws ServletException, IOException {
			try {
				filterChain.doFilter(request, response);
			} catch (ServletException ex) {
				if (ex.getRootCause() instanceof AuthenticationException) {
					response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
					response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
					return;
				}
				if (ex.getRootCause() instanceof AccessDeniedException) {
					response.setHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");
					response.setStatus(HttpServletResponse.SC_FORBIDDEN);
					return;
				}
				throw ex;
			} catch (AuthenticationException ex) {
				response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
				response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			} catch (AccessDeniedException ex) {
				response.setHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");
				response.setStatus(HttpServletResponse.SC_FORBIDDEN);
			}
		}
	}

	static class RecordingAccessLogger extends AccessLogger {
		record LogRecord(String txType, Object body, String status, String label, String correlationId) {
		}

		final List<LogRecord> requests = new ArrayList<>();
		final List<LogRecord> responses = new ArrayList<>();

		@Override
		public void logRequest(String transactionType, Object requestBody) {
			requests.add(new LogRecord(transactionType, requestBody, null, null, MDC.get("correlationId")));
		}

		@Override
		public void logResponse(String transactionType, Object responseBody, Long responseTimeMillis,
				String responseStatus, String responseLabel) {
			responses.add(new LogRecord(transactionType, responseBody, responseStatus, responseLabel, MDC.get("correlationId")));
		}
	}

	static class RecordingErrorLogger extends ErrorLogger {
		final List<String> errors = new ArrayList<>();

		RecordingErrorLogger() {
			setPrintErrorStackInRootLogger(false);
		}

		@Override
		public void logApplicationException(ApplicationException e) {
			errors.add("APP|" + e.getHttpErrorCode() + "|" + e.getMessage() + "|" + MDC.get("correlationId"));
		}

		@Override
		public void logException(Exception e, String status, String label) {
			errors.add("EX|" + status + "|" + label + "|" + MDC.get("correlationId"));
		}
	}

	private JsonMapper jsonMapper;
	private RecordingAccessLogger accessLogger;
	private RecordingErrorLogger errorLogger;
	private MockMvc mockMvc;

	@BeforeEach
	public void setUp() {
		jsonMapper = JsonMapper.builder()
				.addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
				.build();
		accessLogger = new RecordingAccessLogger();
		errorLogger = new RecordingErrorLogger();

		RestLoggingAspect loggingAspect = new RestLoggingAspect(accessLogger);
		AspectJProxyFactory proxyFactory = new AspectJProxyFactory(new TestRestController());
		proxyFactory.addAspect(loggingAspect);
		TestRestController proxiedController = proxyFactory.getProxy();

		RestExceptionHandler exceptionHandler = new RestExceptionHandler(accessLogger, errorLogger);
		CustomProtocolExceptionAdvice protocolAdvice = new CustomProtocolExceptionAdvice(exceptionHandler);
		RestRequestContextFilter contextFilter = new RestRequestContextFilter(accessLogger);
		SimulatedSecurityExceptionTranslationFilter securityFilter = new SimulatedSecurityExceptionTranslationFilter();

		mockMvc = MockMvcBuilders.standaloneSetup(proxiedController)
				.setControllerAdvice(protocolAdvice, exceptionHandler)
				.addFilters(contextFilter, securityFilter)
				.setMessageConverters(new JacksonJsonHttpMessageConverter())
				.build();
	}

	@AfterEach
	public void tearDown() {
		RequestContextHolder.unbind();
	}

	private ProblemDetail readProblemDetail(MvcResult result) {
		try {
			String rawJson = result.getResponse().getContentAsString();
			Assertions.assertFalse(rawJson.contains("\"properties\""),
					"RFC 9457 ProblemDetail extension members must be serialized flat at the root, not nested under 'properties'");
			return jsonMapper.readValue(rawJson, ProblemDetail.class);
		} catch (Exception e) {
			throw new AssertionError("Failed to parse ProblemDetail response: " + e.getMessage(), e);
		}
	}

	private void assertProblem(MvcResult result, int expectedStatus, String expectedDetail, String expectedException) {
		ProblemDetail pd = readProblemDetail(result);
		Assertions.assertEquals(expectedStatus, pd.getStatus());
		Assertions.assertEquals(expectedDetail, pd.getDetail());
		Assertions.assertNotNull(pd.getProperties());
		Assertions.assertEquals(expectedException, pd.getProperties().get("exception"));
	}

	@Test
	public void testHappyPathCreatedLogsOnceWithCorrelationHeader() throws Exception {
		MvcResult result = mockMvc.perform(post("/api/items")
						.header("X-Correlation-Id", "corr-201")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"book\"}"))
				.andExpect(status().isCreated())
				.andReturn();

		Assertions.assertEquals("corr-201", result.getResponse().getHeader("X-Correlation-Id"));
		ItemPayload body = jsonMapper.readValue(result.getResponse().getContentAsString(), ItemPayload.class);
		Assertions.assertEquals("book", body.name());

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals(new ItemPayload("book"), accessLogger.requests.get(0).body());
		Assertions.assertEquals("corr-201", accessLogger.requests.get(0).correlationId());

		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("201", accessLogger.responses.get(0).status());
		Assertions.assertEquals("corr-201", accessLogger.responses.get(0).correlationId());
		Assertions.assertTrue(errorLogger.errors.isEmpty());
		Assertions.assertNull(RequestContextHolder.getContextOrNull());
	}

	@Test
	public void testPolymorphicApplicationExceptionsAndSingleRequestLog() throws Exception {
		// 400 ObjectNotFoundException
		MvcResult res400 = mockMvc.perform(get("/api/items/10")
						.param("mode", "object-not-found")
						.header("X-Tenant", "t1")
						.header("X-Correlation-Id", "corr-app"))
				.andExpect(status().isBadRequest())
				.andReturn();
		assertProblem(res400, 400, "item.object.missing", ObjectNotFoundException.class.getName());

		// Request logged once by aspect, error response logged once by RestExceptionHandler (no filter duplicate!)
		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("400", accessLogger.responses.get(0).status());
		Assertions.assertEquals(List.of("APP|400|item.object.missing|corr-app"), errorLogger.errors);

		// 404 ResourceNotFoundException
		MvcResult res404 = mockMvc.perform(get("/api/items/10").param("mode", "resource-not-found").header("X-Tenant", "t1"))
				.andExpect(status().isNotFound())
				.andReturn();
		assertProblem(res404, 404, "item.resource.missing", ResourceNotFoundException.class.getName());

		// 409 InvalidStateException
		MvcResult res409 = mockMvc.perform(get("/api/items/10").param("mode", "invalid-state").header("X-Tenant", "t1"))
				.andExpect(status().isConflict())
				.andReturn();
		assertProblem(res409, 409, "item.invalid.state", InvalidStateException.class.getName());

		// 422 custom ApplicationException subclass (dynamic getHttpErrorCode)
		MvcResult res422 = mockMvc.perform(get("/api/items/10").param("mode", "unprocessable").header("X-Tenant", "t1"))
				.andReturn();
		Assertions.assertEquals(422, res422.getResponse().getStatus());
		assertProblem(res422, 422, "item.unprocessable", UnprocessableDomainException.class.getName());

		// 500 default ApplicationException
		MvcResult res500 = mockMvc.perform(get("/api/items/10").param("mode", "app-500").header("X-Tenant", "t1"))
				.andExpect(status().isInternalServerError())
				.andReturn();
		assertProblem(res500, 500, "item.app.error", TestException.class.getName());
	}

	@Test
	public void testEarlySpringMvcFailuresHandledByResponseEntityExceptionHandlerAndLoggedOnce() throws Exception {
		// 1. Malformed JSON -> 400 invalid.payload
		MvcResult badJson = mockMvc.perform(post("/api/items")
						.header("X-Correlation-Id", "corr-json")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{not-json"))
				.andExpect(status().isBadRequest())
				.andReturn();
		Assertions.assertEquals("corr-json", badJson.getResponse().getHeader("X-Correlation-Id"));
		assertProblem(badJson, 400, "invalid.payload", "HttpMessageNotReadableException");

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals("POST /api/items", accessLogger.requests.get(0).txType());
		Assertions.assertEquals("corr-json", accessLogger.requests.get(0).correlationId());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals(List.of("EX|400|invalid.payload|corr-json"), errorLogger.errors);

		// 2. Path variable type mismatch -> 400 invalid.arguments
		MvcResult mismatch = mockMvc.perform(get("/api/items/not-a-number").param("mode", "ok").header("X-Tenant", "t1"))
				.andExpect(status().isBadRequest())
				.andReturn();
		assertProblem(mismatch, 400, "invalid.arguments", "InvalidArgumentException");

		// 3. Missing query parameter & missing header -> 400 missing.parameter
		MvcResult missingParam = mockMvc.perform(get("/api/items/1").header("X-Tenant", "t1"))
				.andExpect(status().isBadRequest())
				.andReturn();
		assertProblem(missingParam, 400, "missing.parameter", "MissingServletRequestParameterException");

		MvcResult missingHeader = mockMvc.perform(get("/api/items/1").param("mode", "ok"))
				.andExpect(status().isBadRequest())
				.andReturn();
		assertProblem(missingHeader, 400, "missing.parameter", "MissingRequestHeaderException");

		// 4. HTTP 405 Method Not Allowed (preserving Allow header from ResponseEntityExceptionHandler!)
		MvcResult wrongMethod = mockMvc.perform(post("/api/items/1"))
				.andExpect(status().isMethodNotAllowed())
				.andReturn();
		Assertions.assertEquals("GET", wrongMethod.getResponse().getHeader("Allow"));
		assertProblem(wrongMethod, 405, "method.not.allowed", "HttpRequestMethodNotSupportedException");

		// 5. HTTP 415 Unsupported Media Type
		MvcResult unsupportedMedia = mockMvc.perform(post("/api/items").contentType(MediaType.TEXT_PLAIN).content("plain"))
				.andExpect(status().isUnsupportedMediaType())
				.andReturn();
		assertProblem(unsupportedMedia, 415, "unsupported.media.type", "HttpMediaTypeNotSupportedException");

		// 6. HTTP 404 NoResourceFoundException
		MvcResult noResource = mockMvc.perform(get("/api/items/1").param("mode", "no-resource").header("X-Tenant", "t1"))
				.andExpect(status().isNotFound())
				.andReturn();
		assertProblem(noResource, 404, "resource.not.found", "NoResourceFoundException");
	}

	@Test
	public void testSpringSecurityExceptionsRethrownToSecurityFilterWithRfc6750HeadersAndAccessLog() throws Exception {
		// 1. AuthenticationException -> propagates out of DispatcherServlet to SecurityFilterChain (401 + WWW-Authenticate)
		MvcResult auth401 = mockMvc.perform(get("/api/items/1")
						.param("mode", "auth-401")
						.header("X-Tenant", "t1")
						.header("X-Correlation-Id", "corr-sec-401"))
				.andExpect(status().isUnauthorized())
				.andReturn();
		Assertions.assertEquals("Bearer error=\"invalid_token\"", auth401.getResponse().getHeader("WWW-Authenticate"));
		Assertions.assertEquals("", auth401.getResponse().getContentAsString());

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("401", accessLogger.responses.get(0).status());
		Assertions.assertEquals("invalid_token", accessLogger.responses.get(0).label());
		Assertions.assertEquals("corr-sec-401", accessLogger.responses.get(0).correlationId());
		Assertions.assertTrue(errorLogger.errors.isEmpty(),
				"Security filter rejections must not pollute ERROR_LOG");

		// 2. AccessDeniedException & AuthorizationDeniedException -> rethrown to SecurityFilterChain (403 + WWW-Authenticate)
		MvcResult denied403 = mockMvc.perform(get("/api/items/1")
						.param("mode", "denied-403")
						.header("X-Tenant", "t1"))
				.andExpect(status().isForbidden())
				.andReturn();
		Assertions.assertEquals("Bearer error=\"insufficient_scope\"", denied403.getResponse().getHeader("WWW-Authenticate"));
		Assertions.assertEquals("", denied403.getResponse().getContentAsString());

		MvcResult authz403 = mockMvc.perform(get("/api/items/1")
						.param("mode", "authz-403")
						.header("X-Tenant", "t1"))
				.andExpect(status().isForbidden())
				.andReturn();
		Assertions.assertEquals("Bearer error=\"insufficient_scope\"", authz403.getResponse().getHeader("WWW-Authenticate"));
		Assertions.assertEquals(3, accessLogger.requests.size());
		Assertions.assertEquals(3, accessLogger.responses.size());
		Assertions.assertEquals("403", accessLogger.responses.get(1).status());
		Assertions.assertEquals("insufficient_scope", accessLogger.responses.get(1).label());
		Assertions.assertEquals("403", accessLogger.responses.get(2).status());
		Assertions.assertEquals("insufficient_scope", accessLogger.responses.get(2).label());
		Assertions.assertTrue(errorLogger.errors.isEmpty());
	}

	@Test
	public void testCustomProtocolAdviceLogsOnceViaPublicLogHandledException() throws Exception {
		MvcResult rfc6749 = mockMvc.perform(get("/api/items/1")
						.param("mode", "oauth2-rfc6749")
						.header("X-Tenant", "t1")
						.header("X-Correlation-Id", "corr-oauth2"))
				.andExpect(status().isBadRequest())
				.andReturn();

		Map<?, ?> body = jsonMapper.readValue(rfc6749.getResponse().getContentAsString(), Map.class);
		Assertions.assertEquals("invalid_grant", body.get("error"));
		Assertions.assertEquals("authorization.code.expired", body.get("error_description"));

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("400", accessLogger.responses.get(0).status());
		Assertions.assertEquals("authorization.code.expired", accessLogger.responses.get(0).label());
		Assertions.assertEquals(List.of("EX|400|authorization.code.expired|corr-oauth2"), errorLogger.errors);
	}

	@Test
	public void testConstraintConflictAndUnexpected500Exceptions() throws Exception {
		MvcResult constraint = mockMvc.perform(get("/api/items/1").param("mode", "constraint").header("X-Tenant", "t1"))
				.andExpect(status().isBadRequest())
				.andReturn();
		assertProblem(constraint, 400, "invalid.arguments", "InvalidArgumentException");

		MvcResult duplicateKey = mockMvc.perform(get("/api/items/1").param("mode", "duplicate-key").header("X-Tenant", "t1"))
				.andExpect(status().isConflict())
				.andReturn();
		assertProblem(duplicateKey, 409, "data.integrity.violation", "DataIntegrityViolationException");

		MvcResult optimisticLock = mockMvc.perform(get("/api/items/1").param("mode", "optimistic-lock").header("X-Tenant", "t1"))
				.andExpect(status().isConflict())
				.andReturn();
		assertProblem(optimisticLock, 409, "concurrent.modification", "OptimisticLockingFailureException");

		// Unexpected 500 masks detail for HTTP caller while keeping internal message in server logs
		MvcResult boom500 = mockMvc.perform(get("/api/items/1")
						.param("mode", "boom")
						.header("X-Tenant", "t1")
						.header("X-Correlation-Id", "corr-500"))
				.andExpect(status().isInternalServerError())
				.andReturn();
		assertProblem(boom500, 500, TechnicalError.ERROR_UNKNOWN, TechnicalError.class.getName());
		Assertions.assertTrue(errorLogger.errors.contains("EX|500|internal SQL failure|corr-500"));
	}
}

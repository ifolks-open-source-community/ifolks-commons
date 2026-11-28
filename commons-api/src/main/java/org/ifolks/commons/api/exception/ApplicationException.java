package org.ifolks.commons.api.exception;

/**
 * Base runtime exception for domain and application errors carrying an HTTP status code mapping.
 *
 * @author Nicolas Thibault
 */
public abstract class ApplicationException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ApplicationException() {
		super();
	}

	public ApplicationException(String message) {
		super(message);
	}

	public ApplicationException(String message, Throwable cause) {
		super(message, cause);
	}

	public String getHttpErrorCode() {
		return "500";
	}
}

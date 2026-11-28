package org.ifolks.commons.rest.aspect.logging;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.aop.AspectJUtils;
import org.ifolks.commons.log.aspects.LoggingAspectTemplate;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.exception.RestExceptionMapping;
import org.ifolks.commons.rest.exception.RestExceptionMapping.RestErrorDescriptor;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * A simple logging aspect that logs :
 * <li>The request
 * <li>The response
 * <li>Any exception thrown
 * It uses {@link AccessLogger} and {@link ErrorLogger}
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(2)
public class RestLoggingAspect extends LoggingAspectTemplate {

	/**
	 * Request attribute set when this aspect has already logged an exception in ACCESS_LOG and ERROR_LOG,
	 * allowing {@link org.ifolks.commons.rest.exception.RestExceptionHandler} to avoid duplicate logging.
	 */
	public static final String EXCEPTION_LOGGED_ATTRIBUTE = RestLoggingAspect.class.getName() + ".EXCEPTION_LOGGED";

	@Override
	@Pointcut("@annotation(org.springframework.web.bind.annotation.RequestMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.GetMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PostMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PutMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PatchMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.DeleteMapping)")
	protected void onPointcut() {}

	@Override
	protected Object getRequestBody(ProceedingJoinPoint joinPoint) {
		Method proxiedMethod = AspectJUtils.getProxiedMethodImplementation(joinPoint);
		Object[] args = joinPoint.getArgs();
		Annotation[][] paramsAnnotations = proxiedMethod.getParameterAnnotations();
		for (int i = 0; i < args.length; i++) {
			for (int j = 0; j < paramsAnnotations[i].length; j++) {
				if (paramsAnnotations[i][j].annotationType().equals(RequestBody.class)) {
					return args[i];
				}
			}
		}
		return null;
	}

	@Override
	protected String getFallbackTransactionType(Method proxiedMethod) {
		ServletRequestAttributes servletRequestAttributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
		HttpServletRequest request = servletRequestAttributes.getRequest();
		return request.getMethod() + " " + request.getRequestURI();
	}

	@Override
	protected String resolveExceptionHttpStatus(Exception e) {
		RestErrorDescriptor descriptor = RestExceptionMapping.resolve(e);
		return String.valueOf(descriptor.status().value());
	}

	@Override
	protected String resolveExceptionLabel(Exception e, String status) {
		if ("500".equals(status)) {
			return e.getMessage();
		}
		return RestExceptionMapping.resolve(e).detail();
	}

	@Override
	protected void onExceptionLogged(Exception e) {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			HttpServletRequest request = servletAttributes.getRequest();
			if (request != null) {
				request.setAttribute(EXCEPTION_LOGGED_ATTRIBUTE, Boolean.TRUE);
			}
		}
	}
}

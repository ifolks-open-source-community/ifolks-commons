package org.ifolks.commons.rest.aspect.correlation;

import java.util.List;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.ifolks.commons.log.aspects.RequestContextAspectTemplate;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.springframework.core.annotation.Order;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * An aspect to put the transaction id and correlation id in the {@link RequestContext}.
 * This will be useful for logs tracking.
 *
 * @author Nicolas Thibault
 */
@Aspect
@Order(0)
public class RestRequestAspect extends RequestContextAspectTemplate {

	private List<String> correlationIdHeaders = RestCorrelationIdResolver.DEFAULT_HEADERS;

	public RestRequestAspect() {
		super(RequestChannels.HTTP_REST);
	}

	public void setCorrelationIdHeaders(List<String> correlationIdHeaders) {
		if (correlationIdHeaders != null && !correlationIdHeaders.isEmpty()) {
			this.correlationIdHeaders = List.copyOf(correlationIdHeaders);
		}
	}

	@Override
	@Pointcut("@annotation(org.springframework.web.bind.annotation.RequestMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.GetMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PostMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PutMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.PatchMapping) || "
			+ "@annotation(org.springframework.web.bind.annotation.DeleteMapping)")
	protected void onPointcut() {}

	@Override
	protected String getCorrelationId(JoinPoint joinPoint) {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			HttpServletRequest request = servletAttributes.getRequest();
			return RestCorrelationIdResolver.resolve(request, correlationIdHeaders);
		}
		return null;
	}
}

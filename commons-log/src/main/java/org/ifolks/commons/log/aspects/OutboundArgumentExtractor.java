package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aspectj.lang.ProceedingJoinPoint;

/**
 * Shared argument extraction helper for outbound AOP logging templates.
 * <p>
 * Serializes single-argument calls directly, and multi-argument calls as an ordered
 * {@link LinkedHashMap} keyed by reflection parameter name (compiled with {@code -parameters},
 * falling back to {@code arg0}, {@code arg1}, ...).
 */
final class OutboundArgumentExtractor {

	@FunctionalInterface
	interface IgnoredArgumentPredicate {
		boolean isIgnored(Object arg, Parameter[] parameters, int index);
	}

	private OutboundArgumentExtractor() {
	}

	static Object extractSentBody(ProceedingJoinPoint joinPoint, IgnoredArgumentPredicate ignoredPredicate) {
		Object[] args = joinPoint.getArgs();
		if (args == null || args.length == 0) {
			return null;
		}

		Method method = AspectJUtils.getProxiedMethodImplementation(joinPoint);
		Parameter[] parameters = (method != null) ? method.getParameters() : null;

		Map<String, Object> namedArgs = new LinkedHashMap<>();
		Object singleValue = null;
		int keptCount = 0;

		for (int i = 0; i < args.length; i++) {
			Object arg = args[i];
			if (ignoredPredicate != null && ignoredPredicate.isIgnored(arg, parameters, i)) {
				continue;
			}
			String paramName = (parameters != null && i < parameters.length)
					? parameters[i].getName()
					: ("arg" + i);
			namedArgs.put(paramName, arg);
			singleValue = arg;
			keptCount++;
		}

		if (keptCount == 0) {
			return null;
		}
		if (keptCount == 1) {
			return singleValue;
		}
		return namedArgs;
	}
}

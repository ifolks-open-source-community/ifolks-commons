package org.ifolks.commons.log.aspects;

import java.lang.reflect.Method;
import java.util.Arrays;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;

/**
 * Utility helper resolving the concrete target {@link Method} behind an AspectJ {@link ProceedingJoinPoint}.
 *
 * @author Nicolas Thibault
 */
public final class AspectJUtils {

	private AspectJUtils() {
	}

	public static Method getProxiedMethod(ProceedingJoinPoint joinPoint) {
		return ((MethodSignature) joinPoint.getSignature()).getMethod();
	}

	public static Method getProxiedMethodImplementation(ProceedingJoinPoint joinPoint) {
		Method proxiedMethod = getProxiedMethod(joinPoint);
		Object proxied = joinPoint.getTarget();
		if (proxied == null || proxiedMethod.getDeclaringClass().equals(proxied.getClass())) {
			return proxiedMethod;
		}
		Method[] methods = proxied.getClass().getMethods();
		for (Method method : methods) {
			if (method.getName().equals(proxiedMethod.getName())
					&& Arrays.equals(method.getParameterTypes(), proxiedMethod.getParameterTypes())) {
				return method;
			}
		}
		return proxiedMethod;
	}
}

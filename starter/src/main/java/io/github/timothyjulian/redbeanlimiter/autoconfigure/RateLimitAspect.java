package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;

import io.github.timothyjulian.redbeanlimiter.RateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimitExceededException;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicyProvider;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

@Aspect
class RateLimitAspect {

    private static final Pattern POLICY_NAME = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_-]*");
    private static final Base64.Encoder KEY_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final RedisFixedWindow limiter;
    private final RateLimitPolicyProvider policies;
    private final String keyPrefix;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final DefaultParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final ConcurrentMap<String, Expression> expressions = new ConcurrentHashMap<>();

    RateLimitAspect(RedisFixedWindow limiter, RateLimitPolicyProvider policies, String keyPrefix) {
        this.limiter = limiter;
        this.policies = policies;
        this.keyPrefix = keyPrefix;
    }

    @Around(value = "@annotation(rule)", argNames = "call,rule")
    public Object enforce(ProceedingJoinPoint call, RateLimit rule) throws Throwable {
        String name = rule.value();
        if (!POLICY_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid rate limit policy name: " + name);
        }
        RateLimitPolicy policy = resolvePolicy(rule);
        String key = keyPrefix + ":" + name + ":" + partition(call, rule.key());
        long retryMillis = limiter.retryAfterMillis(key, policy);
        if (retryMillis > 0) {
            throw new RateLimitExceededException(name, Duration.ofMillis(retryMillis));
        }
        return call.proceed();
    }

    private RateLimitPolicy resolvePolicy(RateLimit rule) {
        if (rule.permits() != 0 || !rule.window().isEmpty()) {
            if (rule.permits() < 1 || rule.window().isBlank()) {
                throw new IllegalArgumentException("Inline rate limit requires both permits and window: " + rule.value());
            }
            return new RateLimitPolicy(rule.permits(), DurationStyle.detectAndParse(rule.window()));
        }
        RateLimitPolicy policy = policies.findPolicy(rule.value());
        if (policy == null) {
            throw new IllegalStateException("Missing rate limit policy: " + rule.value());
        }
        return policy;
    }

    private String partition(ProceedingJoinPoint call, String keyExpression) {
        if (keyExpression.isEmpty()) {
            return "";
        }
        Method method = ((MethodSignature) call.getSignature()).getMethod();
        Method targetMethod = AopUtils.getMostSpecificMethod(method, call.getTarget().getClass());
        var context = new MethodBasedEvaluationContext(call.getTarget(), targetMethod, call.getArgs(), parameterNames);
        Object value = expressions.computeIfAbsent(keyExpression, parser::parseExpression).getValue(context);
        if (!(value instanceof String subject) || subject.isBlank()) {
            throw new IllegalArgumentException("Rate limit key expression must return a nonblank string");
        }
        return KEY_ENCODER.encodeToString(subject.getBytes(StandardCharsets.UTF_8));
    }
}

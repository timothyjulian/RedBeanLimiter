package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import io.github.timothyjulian.redbeanlimiter.DynamicRateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimitExceededException;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicyProvider;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

@Aspect
class RateLimitAspect {

    private static final Logger LOGGER = LoggerFactory.getLogger(RateLimitAspect.class);
    private static final Pattern POLICY_NAME = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_-]*");
    private static final Base64.Encoder KEY_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final RedisFixedWindow limiter;
    private final RateLimitPolicyProvider policies;
    private final String keyPrefix;
    private final BeanFactory beans;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final DefaultParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final ConcurrentMap<String, Expression> expressions = new ConcurrentHashMap<>();

    RateLimitAspect(RedisFixedWindow limiter, RateLimitPolicyProvider policies, String keyPrefix, BeanFactory beans) {
        this.limiter = limiter;
        this.policies = policies;
        this.keyPrefix = keyPrefix;
        this.beans = beans;
    }

    @Around(value = "@annotation(rule)", argNames = "call,rule")
    public Object enforce(ProceedingJoinPoint call, RateLimit rule) throws Throwable {
        String name = rule.value();
        if (!POLICY_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid rate limit policy name: " + name);
        }
        RateLimitPolicy policy = resolvePolicy(rule);
        String key = keyPrefix + ":" + name + ":" + partition(call, rule.key());
        rejectIfLimited(name, limiter.retryAfterMillis(key, policy));
        return call.proceed();
    }

    @Around(value = "@annotation(rule)", argNames = "call,rule")
    public Object enforceDynamic(ProceedingJoinPoint call, DynamicRateLimit rule) throws Throwable {
        String sourceContext = rule.sourceContext();
        String key;
        long limit;
        long window;
        TimeUnit unit;
        try {
            var source = beans.getBean(rule.source());
            key = source.getKey(sourceContext);
            limit = source.getLimit(sourceContext);
            window = source.getWindow(sourceContext);
            unit = source.getTimeUnit(sourceContext);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (Exception failure) {
            LOGGER.warn("Skipping dynamic rate limit for {} after a source lookup failure", sourceContext, failure);
            return call.proceed();
        }

        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Dynamic rate limit key must be nonblank");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("Dynamic rate limit must be positive");
        }
        if (window <= 0 || unit == null) {
            throw new IllegalArgumentException("Dynamic rate limit requires a positive window and a time unit");
        }
        Duration duration = Duration.of(window, unit.toChronoUnit());
        if (duration.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("Dynamic rate limit window must be a whole number of milliseconds");
        }
        long windowMillis = duration.toMillis();

        long retryMillis;
        try {
            retryMillis = limiter.retryAfterMillis(key, limit, windowMillis);
        } catch (RuntimeException failure) {
            LOGGER.warn("Skipping dynamic rate limit for {} after a Redis failure", sourceContext, failure);
            return call.proceed();
        }
        rejectIfLimited(sourceContext, retryMillis);
        return call.proceed();
    }

    private static void rejectIfLimited(String name, long retryMillis) {
        if (retryMillis > 0) {
            throw new RateLimitExceededException(name, Duration.ofMillis(retryMillis));
        }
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

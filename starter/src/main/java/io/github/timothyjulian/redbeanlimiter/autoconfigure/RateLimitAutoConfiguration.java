package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import io.github.timothyjulian.redbeanlimiter.RateLimitPolicyProvider;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Registers the rate-limiting aspect and the default policy lookup.
 * @hidden
 */
@AutoConfiguration
@Conditional(RateLimitAutoConfiguration.EnabledCondition.class)
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(RateLimitPolicyProvider.class)
    RateLimitPolicyProvider rateLimitPolicyProvider(RateLimitProperties properties) {
        return properties.policies()::get;
    }

    @Bean
    RateLimitAspect redBeanRateLimitAspect(StringRedisTemplate redis, RateLimitPolicyProvider policies,
            RateLimitProperties properties, BeanFactory beans) {
        return new RateLimitAspect(new RedisFixedWindow(redis), policies, properties.keyPrefix(), beans);
    }

    static final class EnabledCondition extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String property = "redbeanlimiter.enabled";
            var environment = context.getEnvironment();
            var enabled = Binder.get(environment).bind(property, Boolean.class);
            if (!enabled.isBound() && environment.containsProperty(property)) {
                throw new IllegalArgumentException(property + " must be a boolean");
            }
            return enabled.orElse(true)
                    ? ConditionOutcome.match("Rate limiting is enabled")
                    : ConditionOutcome.noMatch(property + " is false");
        }
    }
}

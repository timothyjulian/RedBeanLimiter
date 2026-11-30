package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import io.github.timothyjulian.redbeanlimiter.RateLimitPolicyProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

@AutoConfiguration
@ConditionalOnProperty(prefix = "redbeanlimiter", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(RateLimitPolicyProvider.class)
    RateLimitPolicyProvider rateLimitPolicyProvider(RateLimitProperties properties) {
        return properties.policies()::get;
    }

    @Bean
    RateLimitAspect redBeanRateLimitAspect(StringRedisTemplate redis, RateLimitPolicyProvider policies,
            RateLimitProperties properties) {
        return new RateLimitAspect(new RedisFixedWindow(redis), policies, properties.keyPrefix());
    }
}

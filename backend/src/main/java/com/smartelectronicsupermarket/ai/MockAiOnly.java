package com.smartelectronicsupermarket.ai;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Set;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Mock adapters may be wired only in explicitly opted-in local demo sessions. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(MockAiOnly.Policy.class)
public @interface MockAiOnly {
    final class Policy implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            return Set.of(environment.getActiveProfiles()).equals(Set.of("local-demo", "postgresql"))
                    && "true".equalsIgnoreCase(environment.getProperty("sasms.ai.mock.enabled"));
        }
    }
}

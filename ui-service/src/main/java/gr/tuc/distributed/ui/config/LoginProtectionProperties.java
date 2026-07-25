package gr.tuc.distributed.ui.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "app.auth.login-protection")
@Data
public class LoginProtectionProperties {
    private boolean enabled = true;
    private int maxFailures = 5;
    private Duration lockoutDuration = Duration.ofMinutes(15);
    private Duration attemptWindow = Duration.ofMinutes(15);
    private Duration baseDelay = Duration.ofMillis(250);
    private Duration maxDelay = Duration.ofSeconds(5);
}
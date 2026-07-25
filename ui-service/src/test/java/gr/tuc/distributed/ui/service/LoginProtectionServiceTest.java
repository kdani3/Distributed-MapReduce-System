package gr.tuc.distributed.ui.service;

import gr.tuc.distributed.ui.config.LoginProtectionProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LoginProtectionServiceTest {

    @Test
    void blocksAfterConfiguredFailureThreshold() {
        LoginProtectionProperties properties = new LoginProtectionProperties();
        properties.setEnabled(true);
        properties.setMaxFailures(2);
        properties.setLockoutDuration(Duration.ofMillis(150));
        properties.setAttemptWindow(Duration.ofMinutes(5));
        properties.setBaseDelay(Duration.ZERO);
        properties.setMaxDelay(Duration.ofMillis(200));

        LoginProtectionService service = new LoginProtectionService(properties);

        assertFalse(service.beforeAttempt("alice", "10.0.0.1").blocked());
        service.recordFailure("alice", "10.0.0.1");

        assertFalse(service.beforeAttempt("alice", "10.0.0.1").blocked());
        service.recordFailure("alice", "10.0.0.1");

        LoginProtectionService.LoginDecision decision = service.beforeAttempt("alice", "10.0.0.1");
        assertTrue(decision.blocked());
        assertTrue(decision.retryAfterSeconds() >= 0);
    }

    @Test
    void appliesBackoffDelayBeforeLockout() {
        LoginProtectionProperties properties = new LoginProtectionProperties();
        properties.setEnabled(true);
        properties.setMaxFailures(5);
        properties.setLockoutDuration(Duration.ofSeconds(5));
        properties.setAttemptWindow(Duration.ofMinutes(5));
        properties.setBaseDelay(Duration.ofMillis(50));
        properties.setMaxDelay(Duration.ofMillis(200));

        LoginProtectionService service = new LoginProtectionService(properties);

        service.recordFailure("bob", "10.0.0.2");
        LoginProtectionService.LoginDecision decision = service.beforeAttempt("bob", "10.0.0.2");

        assertFalse(decision.blocked());
        assertEquals(50L, decision.delayMillis());
    }

    @Test
    void recordSuccessClearsFailureState() {
        LoginProtectionProperties properties = new LoginProtectionProperties();
        properties.setEnabled(true);
        properties.setMaxFailures(2);
        properties.setLockoutDuration(Duration.ofSeconds(1));
        properties.setAttemptWindow(Duration.ofMinutes(5));
        properties.setBaseDelay(Duration.ZERO);
        properties.setMaxDelay(Duration.ZERO);

        LoginProtectionService service = new LoginProtectionService(properties);

        service.recordFailure("alice", "10.0.0.1");
        service.recordSuccess("alice", "10.0.0.1");

        assertFalse(service.beforeAttempt("alice", "10.0.0.1").blocked());
        assertEquals(0L, service.beforeAttempt("alice", "10.0.0.1").delayMillis());
    }
}
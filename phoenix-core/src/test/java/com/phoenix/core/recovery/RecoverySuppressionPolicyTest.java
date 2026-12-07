
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryAction;
import com.phoenix.core.config.RecoveryPolicy;
import com.phoenix.core.config.ServiceRecoveryPolicies;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecoverySuppressionPolicyTest {

    private static final String PRIMARY_ID = "payment-1";
    private static final String ALTERNATIVE_ID = "payment-2";

    private ServiceRegistry registry;
    private InMemoryServiceRerouter rerouter;

    private ServiceInstance primary;
    private ServiceInstance alternative;

    private RecoveryPolicy globalPolicy;
    private ServiceRecoveryPolicies servicePolicies;

    private RecoverySuppressionPolicy suppressionPolicy;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        rerouter = new InMemoryServiceRerouter(registry);

        primary = new ServiceInstance(
                PRIMARY_ID,
                "payment",
                "127.0.0.1",
                9001
        );

        alternative = new ServiceInstance(
                ALTERNATIVE_ID,
                "payment",
                "127.0.0.1",
                9002
        );

        primary.setStatus(ServiceStatus.UNHEALTHY);

        alternative.setStatus(ServiceStatus.HEALTHY);

        registry.register(primary);
        registry.register(alternative);

        globalPolicy = RecoveryPolicy.defaults();

        servicePolicies = ServiceRecoveryPolicies.empty();

        suppressionPolicy = new RecoverySuppressionPolicy(
                globalPolicy,
                servicePolicies,
                rerouter
        );
    }

    @Test
    void shouldSuppressNetworkRecoveryWhenValidRouteExists() {

        establishRoute();

        assertTrue(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldNotSuppressNetworkRecoveryWithoutRoute() {

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldNotSuppressCrashRecovery() {

        establishRoute();

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.CRASH)
                )
        );
    }

    @Test
    void shouldNotSuppressTimeoutRecovery() {

        establishRoute();

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.TIMEOUT)
                )
        );
    }

    @Test
    void shouldNotSuppressDependencyRecovery() {

        establishRoute();

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.DEPENDENCY)
                )
        );
    }

    @Test
    void shouldNotSuppressUnknownFailure() {

        establishRoute();

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.UNKNOWN)
                )
        );
    }

    @Test
    void shouldNotSuppressWhenAlternativeBecomesUnhealthy() {

        establishRoute();

        alternative.setStatus(ServiceStatus.UNHEALTHY);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );
    }

    @Test
    void shouldNotSuppressWhenAlternativeBecomesIsolated() {

        establishRoute();

        alternative.setStatus(ServiceStatus.ISOLATED);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );
    }

    @Test
    void shouldNotSuppressWhenAlternativeIsDeregistered() {

        establishRoute();

        registry.deregister(ALTERNATIVE_ID);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldNotSuppressWhenPrimaryIsDeregistered() {

        establishRoute();

        registry.deregister(PRIMARY_ID);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldInvalidateRouteWhenPrimaryRecovers() {

        establishRoute();

        primary.setStatus(ServiceStatus.HEALTHY);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldAllowNewRecoveryAfterFailback() {

        establishRoute();

        primary.setStatus(ServiceStatus.HEALTHY);

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );

        primary.setStatus(ServiceStatus.UNHEALTHY);

        assertFalse(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );

        establishRoute();

        assertTrue(
                suppressionPolicy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldRespectGlobalPolicyOverride() {

        establishRoute();

        RecoveryPolicy overriddenPolicy =
                globalPolicy.withOverrides(
                        Map.of(
                                FailureType.NETWORK,
                                RecoveryAction.ISOLATE
                        )
                );

        RecoverySuppressionPolicy policy =
                new RecoverySuppressionPolicy(
                        overriddenPolicy,
                        servicePolicies,
                        rerouter
                );

        assertFalse(
                policy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldRespectServiceSpecificIsolationOverride() {

        establishRoute();

        ServiceRecoveryPolicies overrides =
                servicePolicies.withOverride(
                        PRIMARY_ID,
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.NETWORK,
                                        RecoveryAction.ISOLATE
                                )
                        )
                );

        RecoverySuppressionPolicy policy =
                new RecoverySuppressionPolicy(
                        globalPolicy,
                        overrides,
                        rerouter
                );

        assertFalse(
                policy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldRespectServiceSpecificReroutingOverride() {

        establishRoute();

        ServiceRecoveryPolicies overrides =
                servicePolicies.withOverride(
                        PRIMARY_ID,
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.REROUTE
                                )
                        )
                );

        RecoverySuppressionPolicy policy =
                new RecoverySuppressionPolicy(
                        globalPolicy,
                        overrides,
                        rerouter
                );

        assertTrue(
                policy.test(
                        failure(FailureType.CRASH)
                )
        );
    }

    @Test
    void shouldInheritGlobalPolicyForMissingServiceOverride() {

        establishRoute();

        ServiceRecoveryPolicies overrides =
                servicePolicies.withOverride(
                        PRIMARY_ID,
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.ISOLATE
                                )
                        )
                );

        RecoverySuppressionPolicy policy =
                new RecoverySuppressionPolicy(
                        globalPolicy,
                        overrides,
                        rerouter
                );

        assertTrue(
                policy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldNotApplyOverrideBelongingToAnotherService() {

        establishRoute();

        ServiceRecoveryPolicies overrides =
                servicePolicies.withOverride(
                        ALTERNATIVE_ID,
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.NETWORK,
                                        RecoveryAction.ISOLATE
                                )
                        )
                );

        RecoverySuppressionPolicy policy =
                new RecoverySuppressionPolicy(
                        globalPolicy,
                        overrides,
                        rerouter
                );

        assertTrue(
                policy.test(
                        failure(FailureType.NETWORK)
                )
        );
    }

    @Test
    void shouldRejectNullFailureEvent() {

        assertThrows(
                NullPointerException.class,
                () -> suppressionPolicy.test(null)
        );
    }

    @Test
    void shouldRejectNullGlobalPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoverySuppressionPolicy(
                        null,
                        servicePolicies,
                        rerouter
                )
        );
    }

    @Test
    void shouldRejectNullDependencies() {

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> new RecoverySuppressionPolicy(
                                globalPolicy,
                                null,
                                rerouter
                        )
                ),

                () -> assertThrows(
                        NullPointerException.class,
                        () -> new RecoverySuppressionPolicy(
                                globalPolicy,
                                servicePolicies,
                                null
                        )
                )
        );
    }

    private void establishRoute() {

        assertTrue(
                rerouter.reroute(
                        PRIMARY_ID,
                        alternative
                )
        );
    }

    private FailureEvent failure(FailureType failureType) {

        return new FailureEvent(
                PRIMARY_ID,
                failureType,
                "Simulated failure for regression testing"
        );
    }
}

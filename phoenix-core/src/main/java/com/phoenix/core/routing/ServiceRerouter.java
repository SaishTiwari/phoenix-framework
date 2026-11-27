
package com.phoenix.core.routing;

import com.phoenix.core.registry.ServiceInstance;

@FunctionalInterface
public interface ServiceRerouter {

    boolean reroute(
            String failedServiceId,
            ServiceInstance alternativeService
    );
}

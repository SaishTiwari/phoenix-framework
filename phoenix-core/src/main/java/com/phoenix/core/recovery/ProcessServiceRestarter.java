
package com.phoenix.core.recovery;

import com.phoenix.core.process.ProcessLifecycleManager;
import com.phoenix.core.registry.ServiceInstance;

import java.util.Objects;

public class ProcessServiceRestarter
        implements ServiceRestarter {

    private final ProcessLifecycleManager lifecycleManager;

    public ProcessServiceRestarter(
            ProcessLifecycleManager lifecycleManager) {

        this.lifecycleManager = Objects.requireNonNull(
                lifecycleManager,
                "Process lifecycle manager must not be null"
        );
    }

    @Override
    public boolean restart(ServiceInstance service) {

        Objects.requireNonNull(
                service,
                "Service instance must not be null"
        );

        return lifecycleManager.restart(
                service.getServiceId()
        );
    }
}

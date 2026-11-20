
package com.phoenix.core.recovery;

import com.phoenix.core.registry.ServiceInstance;

public interface ServiceRestarter {

    boolean restart(ServiceInstance service);

}

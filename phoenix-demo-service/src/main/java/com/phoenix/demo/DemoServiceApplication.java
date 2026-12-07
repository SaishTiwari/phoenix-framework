
package com.phoenix.demo;

import java.util.concurrent.CountDownLatch;

public final class DemoServiceApplication {

    private DemoServiceApplication() {
    }

    public static void main(String[] args)
            throws Exception {

        if (args.length != 3) {

            throw new IllegalArgumentException(
                    "Usage: DemoServiceApplication "
                            + "<serviceId> "
                            + "<serviceName> "
                            + "<port>"
            );
        }

        String serviceId = args[0];

        String serviceName = args[1];

        int port = Integer.parseInt(args[2]);

        try (DemoService service =
                     new DemoService(
                             serviceId,
                             serviceName,
                             port
                     )) {

            Runtime.getRuntime().addShutdownHook(
                    new Thread(
                            service::close,
                            "demo-service-shutdown"
                    )
            );

            service.start();

            System.out.println(
                    "Service started"
            );

            System.out.println(
                    "Service ID: "
                            + service.getServiceId()
            );

            System.out.println(
                    "Service name: "
                            + service.getServiceName()
            );

            System.out.println(
                    "Port: "
                            + service.getPort()
            );

            System.out.println(
                    "Process ID: "
                            + service.getProcessId()
            );

            new CountDownLatch(1).await();
        }
    }
}

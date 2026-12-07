
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;

import java.nio.file.Path;
import java.util.Scanner;
import java.util.Locale;

public final class PhoenixDemoApplication {

    private PhoenixDemoApplication() {
    }

    public static void main(String[] args) throws Exception {

        Path configurationPath = args.length > 0
                ? Path.of(args[0])
                : Path.of(
                "phoenix-demo-service/config/demo.properties"
        );

        PhoenixFramework framework =
                PhoenixFramework.fromConfiguration(
                        configurationPath
                );

        try (
                DemoOrchestrator orchestrator =
                        new DemoOrchestrator(
                                framework,
                                DemoTopology.standard(),
                                DemoProcessFactory.fromCurrentJvm()
                        );

                ResilientDemoClient client =
                        new ResilientDemoClient(
                                framework,
                                java.time.Duration.ofSeconds(1)
                        );

                Scanner scanner = new Scanner(System.in)
        ) {

            Runtime.getRuntime().addShutdownHook(
                    new Thread(
                            orchestrator::close,
                            "phoenix-demo-shutdown"
                    )
            );

            System.out.println(
                    "Starting Phoenix demonstration environment..."
            );

            orchestrator.start();

            DemoDiagnostics diagnostics =
                    new DemoDiagnostics(framework);

            System.out.println(
                    "Phoenix demonstration environment started"
            );

            diagnostics.printServiceStatus();

            printHelp();

            while (true) {

                System.out.print("\nphoenix> ");

                if (!scanner.hasNextLine()) {
                    break;
                }

                String input = scanner.nextLine().trim();

                if (input.isEmpty()) {
                    continue;
                }

                String[] parts = input.split("\\s+");

                String command =
                        parts[0].toLowerCase(Locale.ROOT);

                try {

                    switch (command) {

                        case "status" ->
                                diagnostics.printServiceStatus();

                        case "diagnostics" ->
                                diagnostics.printSnapshot();

                        case "monitoring" ->
                                diagnostics.printMonitoringStatistics();

                        case "recovery" ->
                                diagnostics.printRecoveryStatistics();

                        case "circuits" ->
                                diagnostics.printCircuitBreakerStates();

                        case "events" -> {

                            int limit = parts.length > 1
                                    ? Integer.parseInt(parts[1])
                                    : 10;

                            diagnostics.printRecentEvents(limit);
                        }

                        case "timeline" -> {

                            requireServiceId(parts);

                            diagnostics.printServiceTimeline(
                                    parts[1]
                            );
                        }

                        case "recovery-timeline" -> {

                            requireServiceId(parts);

                            diagnostics.printRecoveryTimeline(
                                    parts[1]
                            );
                        }

                        case "request" -> {

                            requireServiceId(parts);

                            DemoHttpResponse response =
                                    client.execute(parts[1]);

                            System.out.println(
                                    "Requested service: "
                                            + response.requestedServiceId()
                            );

                            System.out.println(
                                    "Responding service: "
                                            + response.respondingServiceId()
                            );

                            System.out.println(
                                    "HTTP status: "
                                            + response.statusCode()
                            );

                            System.out.println(
                                    "Rerouted: "
                                            + response.isRerouted()
                            );

                            System.out.println(
                                    "Duration: "
                                            + response.duration().toMillis()
                                            + " ms"
                            );

                            System.out.println(response.body());
                        }

                        case "help" -> printHelp();

                        case "exit", "quit" -> {

                            System.out.println(
                                    "Shutting down Phoenix..."
                            );

                            return;
                        }

                        default -> System.out.println(
                                "Unknown command. Type help."
                        );
                    }

                } catch (InterruptedException exception) {

                    Thread.currentThread().interrupt();

                    return;

                } catch (Exception exception) {

                    System.out.println(
                            "Command failed: "
                                    + exception.getClass().getSimpleName()
                                    + ": "
                                    + exception.getMessage()
                    );
                }
            }
        }
    }

    private static void requireServiceId(String[] parts) {

        if (parts.length != 2) {

            throw new IllegalArgumentException(
                    "A service ID is required"
            );
        }
    }

    private static void printHelp() {

        System.out.println();
        System.out.println("AVAILABLE COMMANDS");
        System.out.println("----------------------------------------");
        System.out.println("status");
        System.out.println("diagnostics");
        System.out.println("monitoring");
        System.out.println("recovery");
        System.out.println("circuits");
        System.out.println("events [limit]");
        System.out.println("timeline <serviceId>");
        System.out.println("recovery-timeline <serviceId>");
        System.out.println("request <serviceId>");
        System.out.println("help");
        System.out.println("exit");
        System.out.println("----------------------------------------");
    }
}

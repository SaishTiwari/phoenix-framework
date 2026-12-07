
package com.phoenix.demo;

import java.nio.file.Path;
import java.util.Locale;

public final class DemoScenarioApplication {

    private DemoScenarioApplication() {
    }

    public static void main(String[] args) {

        Path configurationPath = args.length > 1
                ? Path.of(args[1])
                : Path.of(
                "phoenix-demo-service/config/demo.properties"
        );

        DemoScenarioRunner runner =
                new DemoScenarioRunner(configurationPath);

        DemoScenario[] scenarios;

        if (args.length == 0
                || "ALL".equalsIgnoreCase(args[0])) {

            scenarios = DemoScenario.values();

        } else {

            try {

                scenarios = new DemoScenario[]{
                        DemoScenario.valueOf(
                                args[0].toUpperCase(Locale.ROOT)
                        )
                };

            } catch (IllegalArgumentException exception) {

                System.err.println(
                        "Unknown scenario: " + args[0]
                );

                System.err.println("Available scenarios:");

                for (DemoScenario scenario :
                        DemoScenario.values()) {

                    System.err.println(scenario.name());
                }

                System.exit(2);
                return;
            }
        }

        int passed = 0;
        int failed = 0;

        for (DemoScenario scenario : scenarios) {

            System.out.println();
            System.out.println(
                    "========================================"
            );

            System.out.println(
                    "SCENARIO: " + scenario.name()
            );

            System.out.println(
                    scenario.getDescription()
            );

            System.out.println(
                    "========================================"
            );

            DemoScenarioResult result =
                    runner.run(scenario);

            printResult(result);

            if (result.successful()) {
                passed++;
            } else {
                failed++;
            }

            if (Thread.currentThread().isInterrupted()) {
                break;
            }
        }

        System.out.println();
        System.out.println(
                "========================================"
        );

        System.out.println("DEMONSTRATION SUMMARY");
        System.out.println("Total: " + scenarios.length);
        System.out.println("Passed: " + passed);
        System.out.println("Failed: " + failed);
        System.out.println(
                "Not executed: "
                        + (scenarios.length - passed - failed)
        );

        System.out.println(
                "========================================"
        );

        if (failed > 0
                || passed != scenarios.length) {

            System.exit(1);
        }
    }

    private static void printResult(
            DemoScenarioResult result) {

        System.out.println();

        System.out.println(
                "Result: "
                        + (result.successful()
                        ? "PASSED"
                        : "FAILED")
        );

        System.out.println(
                "Started at: " + result.startedAt()
        );

        System.out.println(
                "Duration: "
                        + result.durationMillis()
                        + " ms"
        );

        System.out.println(
                "Message: " + result.message()
        );

        System.out.println("Measurements:");

        result.measurements()
                .entrySet()
                .stream()
                .sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry ->
                        System.out.println(
                                "  "
                                        + entry.getKey()
                                        + ": "
                                        + entry.getValue()
                        )
                );
    }
}

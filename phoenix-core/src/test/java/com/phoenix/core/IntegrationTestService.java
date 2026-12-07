
package com.phoenix.core;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

public final class IntegrationTestService {

    private IntegrationTestService() {
    }

    public static void main(String[] args)
            throws Exception {

        int port = Integer.parseInt(args[0]);

        String serviceId = args[1];

        Path pidFile = Path.of(args[2]);

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", port),
                0
        );

        server.createContext(
                "/health",
                exchange -> {

                    byte[] response =
                            "UP".getBytes(
                                    StandardCharsets.UTF_8
                            );

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                response.length
                        );

                        exchange.getResponseBody()
                                .write(response);

                    } finally {

                        exchange.close();
                    }
                }
        );

        server.createContext(
                "/service",
                exchange -> {

                    byte[] response =
                            serviceId.getBytes(
                                    StandardCharsets.UTF_8
                            );

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                response.length
                        );

                        exchange.getResponseBody()
                                .write(response);

                    } finally {

                        exchange.close();
                    }
                }
        );

        Runtime.getRuntime().addShutdownHook(
                new Thread(() -> server.stop(0))
        );

        server.start();

        try {

            Files.writeString(
                    pidFile,
                    Long.toString(
                            ProcessHandle.current().pid()
                    )
            );

            new CountDownLatch(1).await();

        } finally {

            server.stop(0);
        }
    }
}

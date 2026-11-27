
package com.phoenix.core.process;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;

public class TestHttpServiceProcess {

    public static void main(String[] args)
            throws Exception {

        int port = Integer.parseInt(args[0]);

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", port),
                0
        );

        server.createContext("/health", exchange -> {

            byte[] response = "UP".getBytes(
                    StandardCharsets.UTF_8
            );

            try {

                exchange.sendResponseHeaders(
                        200,
                        response.length
                );

                exchange.getResponseBody().write(response);

            } finally {

                exchange.close();
            }
        });

        Runtime.getRuntime().addShutdownHook(
                new Thread(() -> server.stop(0))
        );

        server.start();

        new CountDownLatch(1).await();
    }
}

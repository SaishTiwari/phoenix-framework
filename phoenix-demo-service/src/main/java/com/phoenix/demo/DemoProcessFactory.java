
package com.phoenix.demo;

import com.phoenix.core.process.ProcessConfiguration;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class DemoProcessFactory {

    private final Path javaExecutable;
    private final String classpath;
    private final Path workingDirectory;

    public DemoProcessFactory(
            Path javaExecutable,
            String classpath,
            Path workingDirectory) {

        this.javaExecutable =
                Objects.requireNonNull(javaExecutable)
                        .toAbsolutePath()
                        .normalize();

        Objects.requireNonNull(classpath);

        if (classpath.isBlank()) {

            throw new IllegalArgumentException(
                    "Classpath must not be blank"
            );
        }

        this.classpath = classpath;

        this.workingDirectory =
                Objects.requireNonNull(workingDirectory)
                        .toAbsolutePath()
                        .normalize();

        if (!Files.isRegularFile(this.javaExecutable)
                || !Files.isExecutable(this.javaExecutable)) {

            throw new IllegalArgumentException(
                    "Invalid Java executable: "
                            + this.javaExecutable
            );
        }

        if (!Files.isDirectory(this.workingDirectory)) {

            throw new IllegalArgumentException(
                    "Invalid working directory: "
                            + this.workingDirectory
            );
        }
    }

    public static DemoProcessFactory fromCurrentJvm() {

        Path javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                "java"
        );

        String classpath = Arrays.stream(
                        System.getProperty("java.class.path")
                                .split(
                                        Pattern.quote(
                                                File.pathSeparator
                                        ),
                                        -1
                                )
                )
                .map(entry ->
                        Path.of(entry)
                                .toAbsolutePath()
                                .normalize()
                                .toString())
                .collect(
                        Collectors.joining(
                                File.pathSeparator
                        )
                );

        Path workingDirectory = Path.of(
                System.getProperty("user.dir")
        );

        return new DemoProcessFactory(
                javaExecutable,
                classpath,
                workingDirectory
        );
    }

    public ProcessConfiguration create(
            DemoServiceDefinition service) {

        Objects.requireNonNull(service);

        List<String> command = List.of(
                javaExecutable.toString(),
                "-cp",
                classpath,
                DemoServiceApplication.class.getName(),
                service.serviceId(),
                service.serviceName(),
                Integer.toString(service.port())
        );

        return new ProcessConfiguration(
                command,
                workingDirectory
        );
    }

    public Path getJavaExecutable() {

        return javaExecutable;
    }

    public String getClasspath() {

        return classpath;
    }

    public Path getWorkingDirectory() {

        return workingDirectory;
    }
}

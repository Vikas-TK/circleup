package com.circleup.common.grpc;

import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.ClientAuth;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;

import javax.net.ssl.SSLException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reusable server-side gRPC mutual TLS (mTLS) configuration for CircleUp microservices.
 *
 * <p>Expects C-01 PKCS#8 PEM certificate and key artifacts ({@code <service>.crt},
 * {@code <service>.key}, and {@code ca/ca.crt}). Client certificates signed by the trusted CA
 * are strictly required ({@link ClientAuth#REQUIRE}) with no insecure fallback.
 */
public final class MtlsServerConfig {

    private final Path serverCertPath;
    private final Path serverKeyPath;
    private final Path caCertPath;
    private final SslContext sslContext;

    public MtlsServerConfig(Path serverCertPath, Path serverKeyPath, Path caCertPath) {
        this.serverCertPath = requireReadableFile(serverCertPath, "serverCertPath");
        this.serverKeyPath = requireReadableFile(serverKeyPath, "serverKeyPath");
        this.caCertPath = requireReadableFile(caCertPath, "caCertPath");
        this.sslContext = buildServerSslContext(this.serverCertPath, this.serverKeyPath, this.caCertPath);
    }

    /**
     * Loads certificate, private key, and CA paths from the C-01 {@code infra/certs} layout:
     * {@code <certsRoot>/<serviceName>/<serviceName>.crt}, {@code <serviceName>.key}, and {@code ca/ca.crt}.
     */
    public static MtlsServerConfig fromServiceDirectory(Path certsRoot, String serviceName) {
        Objects.requireNonNull(certsRoot, "certsRoot must not be null");
        if (serviceName == null || serviceName.isBlank()) {
            throw new IllegalArgumentException("serviceName must not be blank");
        }
        String name = serviceName.trim();
        return new MtlsServerConfig(
                certsRoot.resolve(name).resolve(name + ".crt"),
                certsRoot.resolve(name).resolve(name + ".key"),
                certsRoot.resolve("ca").resolve("ca.crt")
        );
    }

    /**
     * Returns the pre-validated Netty {@link SslContext} configured with {@link ClientAuth#REQUIRE}.
     */
    public SslContext sslContext() {
        return sslContext;
    }

    /**
     * Creates a {@link NettyServerBuilder} bound to {@code port} (or {@code 0} for an ephemeral port)
     * with mandatory mTLS enabled.
     */
    public NettyServerBuilder createServerBuilder(int port) {
        validatePort(port);
        return NettyServerBuilder.forPort(port).sslContext(sslContext);
    }

    /**
     * Creates a {@link NettyServerBuilder} bound to {@code host:port} with mandatory mTLS enabled.
     */
    public NettyServerBuilder createServerBuilder(String host, int port) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        validatePort(port);
        return NettyServerBuilder.forAddress(new InetSocketAddress(host.trim(), port)).sslContext(sslContext);
    }

    public Path serverCertPath() {
        return serverCertPath;
    }

    public Path serverKeyPath() {
        return serverKeyPath;
    }

    public Path caCertPath() {
        return caCertPath;
    }

    private static SslContext buildServerSslContext(Path certPath, Path keyPath, Path caPath) {
        try {
            return GrpcSslContexts.forServer(certPath.toFile(), keyPath.toFile())
                    .trustManager(caPath.toFile())
                    .clientAuth(ClientAuth.REQUIRE)
                    .build();
        } catch (SSLException | RuntimeException ex) {
            throw new IllegalStateException("Failed to initialize gRPC server mTLS SslContext", ex);
        }
    }

    private static void validatePort(int port) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 0 and 65535, got: " + port);
        }
    }

    private static Path requireReadableFile(Path path, String name) {
        Objects.requireNonNull(path, name + " must not be null");
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalArgumentException(name + " must be a readable file: " + path);
        }
        return path;
    }
}


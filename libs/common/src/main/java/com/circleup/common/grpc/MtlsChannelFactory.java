package com.circleup.common.grpc;

import io.grpc.ManagedChannel;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;

import javax.net.ssl.SSLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Reusable client-side gRPC mutual TLS (mTLS) channel factory for CircleUp microservices.
 *
 * <p>Loads the calling service's C-01 PKCS#8 PEM key/certificate and trusted CA certificate,
 * enforces server certificate chain and hostname verification (no insecure or plaintext fallback),
 * and manages channel shutdown lifecycle via {@link AutoCloseable}.
 */
public final class MtlsChannelFactory implements AutoCloseable {

    private static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final Path clientCertPath;
    private final Path clientKeyPath;
    private final Path caCertPath;
    private final SslContext sslContext;
    private final Set<ManagedChannel> managedChannels = ConcurrentHashMap.newKeySet();
    private final Object lifecycleLock = new Object();
    private boolean closed = false;

    public MtlsChannelFactory(Path clientCertPath, Path clientKeyPath, Path caCertPath) {
        this.clientCertPath = requireReadableFile(clientCertPath, "clientCertPath");
        this.clientKeyPath = requireReadableFile(clientKeyPath, "clientKeyPath");
        this.caCertPath = requireReadableFile(caCertPath, "caCertPath");
        this.sslContext = buildClientSslContext(this.clientCertPath, this.clientKeyPath, this.caCertPath);
    }

    /**
     * Loads client certificate, private key, and CA paths from the C-01 {@code infra/certs} layout:
     * {@code <certsRoot>/<serviceName>/<serviceName>.crt}, {@code <serviceName>.key}, and {@code ca/ca.crt}.
     */
    public static MtlsChannelFactory fromServiceDirectory(Path certsRoot, String serviceName) {
        Objects.requireNonNull(certsRoot, "certsRoot must not be null");
        if (serviceName == null || serviceName.isBlank()) {
            throw new IllegalArgumentException("serviceName must not be blank");
        }
        String name = serviceName.trim();
        return new MtlsChannelFactory(
                certsRoot.resolve(name).resolve(name + ".crt"),
                certsRoot.resolve(name).resolve(name + ".key"),
                certsRoot.resolve("ca").resolve("ca.crt")
        );
    }

    /**
     * Creates and tracks a mTLS {@link ManagedChannel} to {@code host:port} with full TLS
     * certificate chain and hostname verification enabled.
     */
    public ManagedChannel createChannel(String host, int port) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535, got: " + port);
        }
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("MtlsChannelFactory has already been closed");
            }
            ManagedChannel channel = NettyChannelBuilder.forAddress(host.trim(), port)
                    .sslContext(sslContext)
                    .build();
            managedChannels.add(channel);
            return channel;
        }
    }

    /**
     * Gracefully shuts down a tracked channel and removes it from lifecycle tracking.
     */
    public void shutdownChannel(ManagedChannel channel, Duration timeout) {
        if (channel == null) {
            return;
        }
        Objects.requireNonNull(timeout, "timeout must not be null");
        managedChannels.remove(channel);
        shutdownSingleChannel(channel, timeout);
    }

    /**
     * Returns the number of currently tracked channels not yet explicitly shut down.
     */
    public int trackedChannelCount() {
        return managedChannels.size();
    }

    @Override
    public void close() {
        Set<ManagedChannel> toClose;
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = Set.copyOf(managedChannels);
            managedChannels.clear();
        }
        for (ManagedChannel channel : toClose) {
            shutdownSingleChannel(channel, DEFAULT_SHUTDOWN_TIMEOUT);
        }
    }

    public Path clientCertPath() {
        return clientCertPath;
    }

    public Path clientKeyPath() {
        return clientKeyPath;
    }

    public Path caCertPath() {
        return caCertPath;
    }

    private static SslContext buildClientSslContext(Path certPath, Path keyPath, Path caPath) {
        try {
            return GrpcSslContexts.forClient()
                    .keyManager(certPath.toFile(), keyPath.toFile())
                    .trustManager(caPath.toFile())
                    .build();
        } catch (SSLException | RuntimeException ex) {
            throw new IllegalStateException("Failed to initialize gRPC client mTLS SslContext", ex);
        }
    }

    private static void shutdownSingleChannel(ManagedChannel channel, Duration timeout) {
        channel.shutdown();
        try {
            long millis = Math.max(1L, timeout.toMillis());
            if (!channel.awaitTermination(millis, TimeUnit.MILLISECONDS)) {
                channel.shutdownNow();
            }
        } catch (InterruptedException ex) {
            channel.shutdownNow();
            Thread.currentThread().interrupt();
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


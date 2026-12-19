package com.circleup.common.grpc;

import io.grpc.CallOptions;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerServiceDefinition;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.ServerCalls;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MtlsGrpcIntegrationTest {

    private static final MethodDescriptor<String, String> PING_METHOD = MethodDescriptor.<String, String>newBuilder()
            .setType(MethodDescriptor.MethodType.UNARY)
            .setFullMethodName(MethodDescriptor.generateFullMethodName("circleup.test.PingService", "Ping"))
            .setRequestMarshaller(new Utf8Marshaller())
            .setResponseMarshaller(new Utf8Marshaller())
            .build();

    @TempDir
    Path tempDir;

    @Test
    void trustedMtlsCommunicationSucceedsAndManagesChannelLifecycle() throws Exception {
        CertBundle bundle = generateTestCertBundle(tempDir);

        MtlsServerConfig serverConfig = MtlsServerConfig.fromServiceDirectory(bundle.certsRoot(), "auth-service");
        Server server = startPingServer(serverConfig);

        try (MtlsChannelFactory channelFactory = MtlsChannelFactory.fromServiceDirectory(bundle.certsRoot(), "group-service")) {
            ManagedChannel channel = channelFactory.createChannel("localhost", server.getPort());
            assertThat(channelFactory.trackedChannelCount()).isEqualTo(1);

            String response = ClientCalls.blockingUnaryCall(channel, PING_METHOD, CallOptions.DEFAULT, "hello");
            assertThat(response).isEqualTo("pong:hello");

            channelFactory.shutdownChannel(channel, Duration.ofSeconds(2));
            assertThat(channel.isShutdown()).isTrue();
            assertThat(channelFactory.trackedChannelCount()).isZero();

            ManagedChannel second = channelFactory.createChannel("localhost", server.getPort());
            assertThat(channelFactory.trackedChannelCount()).isEqualTo(1);
            channelFactory.close();
            assertThat(second.isShutdown()).isTrue();
            assertThat(channelFactory.trackedChannelCount()).isZero();

            assertThatThrownBy(() -> channelFactory.createChannel("localhost", server.getPort()))
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            shutdownServer(server);
        }
    }

    @Test
    void serverRejectsMissingClientCertificateUnderMtls() throws Exception {
        CertBundle bundle = generateTestCertBundle(tempDir);

        MtlsServerConfig serverConfig = MtlsServerConfig.fromServiceDirectory(bundle.certsRoot(), "auth-service");
        Server server = startPingServer(serverConfig);

        // Client trusts CA but provides NO client certificate
        SslContext tlsOnlyClientContext = GrpcSslContexts.forClient()
                .trustManager(bundle.caCert().toFile())
                .build();
        ManagedChannel channel = NettyChannelBuilder.forAddress("localhost", server.getPort())
                .sslContext(tlsOnlyClientContext)
                .build();

        try {
            assertThatThrownBy(() ->
                    ClientCalls.blockingUnaryCall(channel, PING_METHOD, CallOptions.DEFAULT, "ping")
            ).isInstanceOf(StatusRuntimeException.class);
        } finally {
            channel.shutdownNow();
            channel.awaitTermination(2, TimeUnit.SECONDS);
            shutdownServer(server);
        }
    }

    @Test
    void serverRejectsUntrustedClientCertificate() throws Exception {
        CertBundle bundle = generateTestCertBundle(tempDir);

        MtlsServerConfig serverConfig = MtlsServerConfig.fromServiceDirectory(bundle.certsRoot(), "auth-service");
        Server server = startPingServer(serverConfig);

        // Client presents rogue cert signed by untrusted Rogue CA
        try (MtlsChannelFactory rogueClientFactory = new MtlsChannelFactory(
                bundle.rogueCert(),
                bundle.rogueKey(),
                bundle.caCert()
        )) {
            ManagedChannel channel = rogueClientFactory.createChannel("localhost", server.getPort());
            assertThatThrownBy(() ->
                    ClientCalls.blockingUnaryCall(channel, PING_METHOD, CallOptions.DEFAULT, "ping")
            ).isInstanceOf(StatusRuntimeException.class);
        } finally {
            shutdownServer(server);
        }
    }

    @Test
    void clientRejectsUntrustedServerCertificate() throws Exception {
        CertBundle bundle = generateTestCertBundle(tempDir);

        MtlsServerConfig rogueServerConfig = new MtlsServerConfig(
                bundle.rogueCert(),
                bundle.rogueKey(),
                bundle.caCert()
        );
        Server rogueServer = startPingServer(rogueServerConfig);

        try (MtlsChannelFactory trustedClientFactory = MtlsChannelFactory.fromServiceDirectory(bundle.certsRoot(), "group-service")) {
            ManagedChannel channel = trustedClientFactory.createChannel("localhost", rogueServer.getPort());
            assertThatThrownBy(() ->
                    ClientCalls.blockingUnaryCall(channel, PING_METHOD, CallOptions.DEFAULT, "ping")
            ).isInstanceOf(StatusRuntimeException.class);
        } finally {
            shutdownServer(rogueServer);
        }
    }

    @Test
    void clientRejectsServerCertificateWithMismatchedHostname() throws Exception {
        CertBundle bundle = generateTestCertBundle(tempDir);

        // Server certificate signed by trusted CA, but SAN only contains DNS:wrong-host (not localhost)
        MtlsServerConfig mismatchedHostServerConfig = MtlsServerConfig.fromServiceDirectory(
                bundle.certsRoot(),
                "wrong-host-service"
        );
        Server server = startPingServer(mismatchedHostServerConfig);

        try (MtlsChannelFactory trustedClientFactory = MtlsChannelFactory.fromServiceDirectory(bundle.certsRoot(), "group-service")) {
            ManagedChannel channel = trustedClientFactory.createChannel("localhost", server.getPort());
            assertThatThrownBy(() ->
                    ClientCalls.blockingUnaryCall(channel, PING_METHOD, CallOptions.DEFAULT, "ping")
            ).isInstanceOf(StatusRuntimeException.class);
        } finally {
            shutdownServer(server);
        }
    }

    @Test
    void rejectsMissingCorruptCertificatesAndInvalidPortsOrHosts() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.crt");
        assertThatThrownBy(() -> MtlsServerConfig.fromServiceDirectory(tempDir, "auth-service"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MtlsChannelFactory.fromServiceDirectory(tempDir, "group-service"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MtlsServerConfig(missing, missing, missing))
                .isInstanceOf(IllegalArgumentException.class);

        CertBundle bundle = generateTestCertBundle(tempDir);
        MtlsServerConfig serverConfig = MtlsServerConfig.fromServiceDirectory(bundle.certsRoot(), "auth-service");
        assertThatThrownBy(() -> serverConfig.createServerBuilder(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> serverConfig.createServerBuilder(65536))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> serverConfig.createServerBuilder(" ", 9081))
                .isInstanceOf(IllegalArgumentException.class);

        // Port-only server builder overload also works with mTLS
        Server portOnlyServer = serverConfig.createServerBuilder(0)
                .addService(ServerServiceDefinition.builder("circleup.test.PingService")
                        .addMethod(PING_METHOD, ServerCalls.asyncUnaryCall((req, obs) -> {
                            obs.onNext("pong:" + req);
                            obs.onCompleted();
                        }))
                        .build())
                .build()
                .start();
        try (MtlsChannelFactory factory = MtlsChannelFactory.fromServiceDirectory(bundle.certsRoot(), "group-service")) {
            assertThatThrownBy(() -> factory.createChannel(" ", 9081))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> factory.createChannel("localhost", 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> factory.createChannel("localhost", 70000))
                    .isInstanceOf(IllegalArgumentException.class);

            ManagedChannel ch = factory.createChannel("localhost", portOnlyServer.getPort());
            assertThat(ClientCalls.blockingUnaryCall(ch, PING_METHOD, CallOptions.DEFAULT, "port"))
                    .isEqualTo("pong:port");
            factory.shutdownChannel(null, Duration.ofSeconds(1));
            factory.close();
            factory.close(); // idempotent close
        } finally {
            shutdownServer(portOnlyServer);
        }

        // Corrupt PEM files fail fast at construction
        Path corrupt = tempDir.resolve("corrupt.pem");
        Files.writeString(corrupt, "not-a-valid-pem", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new MtlsServerConfig(corrupt, corrupt, bundle.caCert()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MtlsChannelFactory(corrupt, corrupt, bundle.caCert()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Server startPingServer(MtlsServerConfig serverConfig) throws Exception {
        ServerServiceDefinition service = ServerServiceDefinition.builder("circleup.test.PingService")
                .addMethod(PING_METHOD, ServerCalls.asyncUnaryCall((request, responseObserver) -> {
                    responseObserver.onNext("pong:" + request);
                    responseObserver.onCompleted();
                }))
                .build();

        return serverConfig.createServerBuilder("127.0.0.1", 0)
                .addService(service)
                .build()
                .start();
    }

    private static void shutdownServer(Server server) throws InterruptedException {
        if (server != null) {
            server.shutdown();
            if (!server.awaitTermination(2, TimeUnit.SECONDS)) {
                server.shutdownNow();
            }
        }
    }

    private static CertBundle generateTestCertBundle(Path workDir) throws Exception {
        Path certsRoot = workDir.resolve("certs");
        Path caDir = certsRoot.resolve("ca");
        Path pkiWork = workDir.resolve("pki-work");
        Files.createDirectories(caDir);
        Files.createDirectories(pkiWork);

        char[] pass = "changeit".toCharArray();
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();

        // 1. Trusted Dev CA
        Path caP12 = pkiWork.resolve("ca.p12");
        runKeytool(keytool, "-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=CircleUp Test CA,O=CircleUp", "-validity", "30",
                "-ext", "bc:c=ca:true,pathlen:0", "-ext", "ku:c=keyCertSign,cRLSign",
                "-keystore", caP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        Path caCrt = caDir.resolve("ca.crt");
        runKeytool(keytool, "-exportcert", "-rfc", "-alias", "ca",
                "-keystore", caP12.toString(), "-storepass", "changeit", "-file", caCrt.toString());

        // 2. Trusted service certs matching C-01 layout
        issueServiceCert(keytool, pkiWork, caP12, "ca", certsRoot.resolve("auth-service"), "auth-service",
                "dns:auth-service,dns:localhost,ip:127.0.0.1", pass);
        issueServiceCert(keytool, pkiWork, caP12, "ca", certsRoot.resolve("group-service"), "group-service",
                "dns:group-service,dns:localhost,ip:127.0.0.1", pass);
        issueServiceCert(keytool, pkiWork, caP12, "ca", certsRoot.resolve("wrong-host-service"), "wrong-host-service",
                "dns:wrong-host", pass);

        // 3. Untrusted Rogue CA + Rogue cert
        Path rogueCaP12 = pkiWork.resolve("rogue-ca.p12");
        runKeytool(keytool, "-genkeypair", "-alias", "rogue-ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=Rogue CA", "-validity", "30",
                "-ext", "bc:c=ca:true", "-ext", "ku:c=keyCertSign",
                "-keystore", rogueCaP12.toString(), "-storetype", "PKCS12", "-storepass", "changeit");
        Path rogueDir = workDir.resolve("rogue");
        issueServiceCert(keytool, pkiWork, rogueCaP12, "rogue-ca", rogueDir, "rogue",
                "dns:auth-service,dns:localhost,ip:127.0.0.1", pass);

        return new CertBundle(
                certsRoot,
                caCrt,
                rogueDir.resolve("rogue.crt"),
                rogueDir.resolve("rogue.key")
        );
    }

    private static void issueServiceCert(
            String keytool,
            Path pkiWork,
            Path caP12,
            String caAlias,
            Path outDir,
            String name,
            String sanExt,
            char[] pass
    ) throws Exception {
        Files.createDirectories(outDir);
        Path ks = pkiWork.resolve(name + ".p12");
        Path csr = pkiWork.resolve(name + ".csr");
        Path crt = outDir.resolve(name + ".crt");
        Path keyPem = outDir.resolve(name + ".key");

        runKeytool(keytool, "-genkeypair", "-alias", name, "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=" + name + ",O=CircleUp", "-validity", "30",
                "-keystore", ks.toString(), "-storetype", "PKCS12", "-storepass", "changeit");

        runKeytool(keytool, "-certreq", "-alias", name,
                "-keystore", ks.toString(), "-storepass", "changeit", "-file", csr.toString());

        runKeytool(keytool, "-gencert", "-rfc", "-alias", caAlias,
                "-keystore", caP12.toString(), "-storepass", "changeit",
                "-infile", csr.toString(), "-outfile", crt.toString(),
                "-validity", "30",
                "-ext", "bc:c=ca:false",
                "-ext", "ku:c=digitalSignature,keyEncipherment",
                "-ext", "eku=serverAuth,clientAuth",
                "-ext", "san=" + sanExt);

        // Export PKCS#8 private key PEM matching C-01 openssl genpkey output
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(ks)) {
            store.load(in, pass);
        }
        Key key = store.getKey(name, pass);
        Certificate caAndLeaf = store.getCertificate(name);
        assertThat(caAndLeaf).isNotNull();
        String encoded = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(key.getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\n" + encoded + "\n-----END PRIVATE KEY-----\n";
        Files.writeString(keyPem, pem, StandardCharsets.UTF_8);
    }

    private static void runKeytool(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        for (String a : args) {
            cmd.add(a);
        }
        Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("keytool failed (exit " + exit + "): " + output);
        }
    }

    private record CertBundle(Path certsRoot, Path caCert, Path rogueCert, Path rogueKey) {
    }

    private static final class Utf8Marshaller implements MethodDescriptor.Marshaller<String> {
        @Override
        public InputStream stream(String value) {
            return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public String parse(InputStream stream) {
            try {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
    }
}


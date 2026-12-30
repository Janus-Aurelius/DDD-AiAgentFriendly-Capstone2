package com.retail.pim.dam.infrastructure.aws;

import com.retail.pim.dam.application.services.CampaignPng;
import com.retail.pim.dam.application.services.PrivatePngObjects;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Lab-only adapter using curl's established SigV4 implementation against private loopback S3. */
public final class LoopbackS3PngObjects implements PrivatePngObjects {
    private final String bucketUrl;
    private final String authentication;

    public LoopbackS3PngObjects(URI endpoint, String bucket, String access, String secret) {
        if (!"http".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost()) || endpoint.getPort() < 1
                || !endpoint.getRawPath().isEmpty() || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null
                || endpoint.getRawUserInfo() != null || !bucket.matches("[a-z0-9-]{3,63}")
                || !access.matches("[A-Za-z0-9_./+=-]{3,128}") || !secret.matches("[A-Za-z0-9_./+=-]{8,128}")) {
            throw new IllegalArgumentException("A private loopback S3 lab configuration is required");
        }
        bucketUrl = endpoint + "/" + bucket;
        authentication = "user = \"" + access + ":" + secret + "\"\n";
    }

    @Override
    public void put(String key, byte[] bytes) {
        if (bytes.length == 0 || bytes.length > CampaignPng.MAX_BYTES) {
            throw new IllegalArgumentException("PNG storage limit exceeded");
        }
        call("PUT", key, bytes);
    }

    @Override
    public byte[] get(String key) {
        return call("GET", key, null);
    }

    @Override
    public void delete(String key) {
        call("DELETE", key, null);
    }

    private byte[] call(String method, String key, byte[] bytes) {
        if (!key.matches("(original|thumbnail)/[0-9a-f-]{36}")) {
            throw new IllegalArgumentException("Invalid private object identity");
        }
        Path input = null;
        Path output = null;
        Process process = null;
        try {
            output = Files.createTempFile("dam-s3-response-", ".tmp");
            var args = new ArrayList<>(List.of("curl", "--disable", "--config", "-", "--silent",
                    "--max-time", "5", "--connect-timeout", "2", "--max-filesize", String.valueOf(CampaignPng.MAX_BYTES),
                    "--noproxy", "*", "--aws-sigv4", "aws:amz:us-east-1:s3", "--request", method,
                    "--output", output.toString(), "--write-out", "%{http_code}"));
            if (bytes != null) {
                input = Files.createTempFile("dam-s3-upload-", ".png");
                Files.write(input, bytes);
                args.addAll(List.of("--header", "Content-Type: image/png", "--data-binary", "@" + input));
            }
            args.add(bucketUrl + "/" + key);
            process = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try (var config = process.getOutputStream()) {
                config.write(authentication.getBytes(StandardCharsets.US_ASCII));
            }
            if (!process.waitFor(7, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Private object storage transport exceeded its deadline");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Private object storage transport failed with curl status "
                        + process.exitValue());
            }
            String status = new String(process.getInputStream().readNBytes(3), StandardCharsets.US_ASCII);
            if (!status.startsWith("2") || Files.size(output) > CampaignPng.MAX_BYTES) {
                throw new IllegalStateException("Private object storage request failed");
            }
            return "GET".equals(method) ? Files.readAllBytes(output) : new byte[0];
        } catch (IOException failure) {
            throw new IllegalStateException("Private object storage unavailable", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Private object storage interrupted", interrupted);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            removeTemporary(input);
            removeTemporary(output);
        }
    }

    private static void removeTemporary(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException failure) {
                throw new IllegalStateException("Could not remove private transport scratch file", failure);
            }
        }
    }
}

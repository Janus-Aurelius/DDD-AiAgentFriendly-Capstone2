package com.retail.pim.dam.application.services;

import com.retail.pim.shared.exceptions.DomainException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Bounded PNG validation and the lab's fixed, aspect-preserving rendition specification. */
public final class CampaignPng {
    public static final int MAX_BYTES = 1_048_576;
    public static final String SPECIFICATION = "jdk-png-argb-nearest-128-v1";
    private static final byte[] SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    public record Thumbnail(byte[] bytes, int width, int height) {}

    public BufferedImage decode(byte[] contents) {
        validateChunks(contents);
        var readers = ImageIO.getImageReadersByFormatName("png");
        while (readers.hasNext()) {
            var reader = readers.next();
            try {
                if (!reader.getClass().getName().equals("com.sun.imageio.plugins.png.PNGImageReader")) {
                    continue;
                }
                try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(contents))) {
                    reader.setInput(input, true, true);
                    if (reader.getWidth(0) > 1024 || reader.getHeight(0) > 1024) {
                        throw invalid();
                    }
                    return reader.read(0);
                } catch (IOException | IllegalArgumentException malformed) {
                    throw invalid();
                }
            } finally {
                reader.dispose();
            }
        }
        throw new IllegalStateException("Pinned JDK PNG reader unavailable");
    }

    public Thumbnail makeThumbnail(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int side = Math.max(width, height);
        if (side > 128) {
            width = Math.max(1, (width * 128 + side / 2) / side);
            height = Math.max(1, (height * 128 + side / 2) / side);
        }
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, source.getRGB(x * source.getWidth() / width, y * source.getHeight() / height));
            }
        }
        var writers = ImageIO.getImageWritersByFormatName("png");
        while (writers.hasNext()) {
            var writer = writers.next();
            try {
                if (!writer.getClass().getName().equals("com.sun.imageio.plugins.png.PNGImageWriter")) {
                    continue;
                }
                var bytes = new ByteArrayOutputStream();
                try (var output = new MemoryCacheImageOutputStream(bytes)) {
                    writer.setOutput(output);
                    writer.write(null, new javax.imageio.IIOImage(image, null, null), writer.getDefaultWriteParam());
                } catch (IOException failure) {
                    throw new IllegalStateException("PNG rendition processing failed", failure);
                }
                return new Thumbnail(bytes.toByteArray(), width, height);
            } finally {
                writer.dispose();
            }
        }
        throw new IllegalStateException("Pinned JDK PNG writer unavailable");
    }

    private static void validateChunks(byte[] bytes) {
        if (bytes == null || bytes.length < 33 || bytes.length > MAX_BYTES
                || !Arrays.equals(SIGNATURE, 0, SIGNATURE.length, bytes, 0, SIGNATURE.length)) {
            throw invalid();
        }
        var input = ByteBuffer.wrap(bytes);
        input.position(SIGNATURE.length);
        boolean first = true;
        boolean data = false;
        while (input.remaining() >= 12) {
            int length = input.getInt();
            int offset = input.position();
            if (length < 0 || length > input.remaining() - 8) {
                throw invalid();
            }
            String type = new String(bytes, offset, 4, StandardCharsets.US_ASCII);
            if (first) {
                if (!"IHDR".equals(type) || length != 13) {
                    throw invalid();
                }
                int width = input.getInt(offset + 4);
                int height = input.getInt(offset + 8);
                if (width < 1 || height < 1 || width > 1024 || height > 1024) {
                    throw invalid();
                }
                first = false;
            } else if ("IHDR".equals(type) || "acTL".equals(type) || "fcTL".equals(type) || "fdAT".equals(type)
                    || "iCCP".equals(type) || "iTXt".equals(type) || "zTXt".equals(type)) {
                throw invalid();
            }
            input.position(offset + 4 + length);
            var crc = new CRC32();
            crc.update(bytes, offset, 4 + length);
            if ((int) crc.getValue() != input.getInt()) {
                throw invalid();
            }
            data |= "IDAT".equals(type);
            if ("IEND".equals(type)) {
                if (data && length == 0 && !input.hasRemaining()) {
                    return;
                }
                throw invalid();
            }
        }
        throw invalid();
    }

    private static DomainException invalid() {
        return new DomainException("A valid bounded, non-animated lab PNG is required");
    }
}

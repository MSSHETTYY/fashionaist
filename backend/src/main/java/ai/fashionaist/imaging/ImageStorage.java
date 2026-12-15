package ai.fashionaist.imaging;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Local-disk image store behind a small port, so MinIO/S3 can replace it without touching callers.
 * Images are only reachable by the AI service through short-lived HMAC-signed URLs.
 */
@Component
public class ImageStorage {

    public static final long MAX_BYTES = 8L * 1024 * 1024;

    private final Path root;
    private final byte[] urlSecret;
    private final String internalBaseUrl;

    public ImageStorage(@Value("${fashionaist.storage.dir:./data/images}") String dir,
                        @Value("${fashionaist.storage.url-secret}") String urlSecret,
                        @Value("${fashionaist.storage.internal-base-url:http://localhost:8080}") String internalBaseUrl) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
        this.urlSecret = urlSecret.getBytes(StandardCharsets.UTF_8);
        this.internalBaseUrl = internalBaseUrl;
    }

    /** JPEG, PNG or WebP by magic bytes; the client's Content-Type header is not trusted. */
    public static String sniffContentType(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String store(UUID owner, byte[] bytes, String contentType) {
        String ext = switch (contentType) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
        String key = owner + "/" + UUID.randomUUID() + ext;
        try {
            Path target = resolve(key);
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot store image", e);
        }
    }

    public byte[] read(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read image", e);
        }
    }

    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete image", e);
        }
    }

    public String signedUrl(UUID imageId, long ttlSeconds) {
        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        return internalBaseUrl + "/internal/images/" + imageId + "?exp=" + exp + "&sig=" + sign(imageId, exp);
    }

    public boolean verify(UUID imageId, long exp, String sig) {
        return exp >= Instant.now().getEpochSecond()
                && MessageDigest.isEqual(sign(imageId, exp).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(UUID imageId, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(urlSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((imageId + ":" + exp).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Bad storage key");
        }
        return p;
    }
}

package tw.gigradar.service;

import static tw.gigradar.service.Errors.badRequest;
import static tw.gigradar.service.Errors.notFound;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tw.gigradar.security.AppUserDetails;

@Service
public class ProductImageStorageService {

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000L;

    private final Guard guard;
    private final Path directory;

    public ProductImageStorageService(Guard guard,
                                      @Value("${app.uploads.product-images-dir:uploads/product-images}") String directory) {
        this.guard = guard;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public String store(AppUserDetails me, MultipartFile file) {
        guard.myPerformer(me);
        if (file == null || file.isEmpty()) throw badRequest("請選擇商品照片");
        if (file.getSize() > MAX_FILE_SIZE) throw badRequest("商品照片不能超過 10 MB");

        String extension = validateImage(file);
        String fileName = UUID.randomUUID() + "." + extension;
        try (InputStream input = file.getInputStream()) {
            Files.createDirectories(directory);
            Files.copy(input, directory.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("商品照片儲存失敗", e);
        }
        return "/api/products/images/" + fileName;
    }

    public StoredImage load(String fileName) {
        if (fileName == null || !fileName.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|gif)")) {
            throw notFound("找不到這張商品照片");
        }
        Path file = directory.resolve(fileName).normalize();
        if (!file.startsWith(directory) || !Files.isRegularFile(file)) throw notFound("找不到這張商品照片");
        MediaType type = switch (file.getFileName().toString().substring(fileName.lastIndexOf('.') + 1)) {
            case "jpg" -> MediaType.IMAGE_JPEG;
            case "png" -> MediaType.IMAGE_PNG;
            default -> MediaType.IMAGE_GIF;
        };
        return new StoredImage(new FileSystemResource(file), type);
    }

    private static String validateImage(MultipartFile file) {
        try (InputStream input = file.getInputStream();
             ImageInputStream imageInput = ImageIO.createImageInputStream(input)) {
            if (imageInput == null) throw badRequest("無法讀取商品照片");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) throw badRequest("照片格式僅支援 JPG、PNG 或 GIF");
            ImageReader reader = readers.next();
            try {
                reader.setInput(imageInput, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                String extension = switch (format) {
                    case "jpg", "jpeg" -> "jpg";
                    case "png" -> "png";
                    case "gif" -> "gif";
                    default -> throw badRequest("照片格式僅支援 JPG、PNG 或 GIF");
                };
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                    throw badRequest("商品照片尺寸過大，請選擇較小的圖片");
                }
                BufferedImage decoded = reader.read(0);
                if (decoded == null) throw badRequest("商品照片檔案無效");
                return extension;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw badRequest("無法讀取商品照片");
        }
    }

    public record StoredImage(Resource resource, MediaType mediaType) {}
}

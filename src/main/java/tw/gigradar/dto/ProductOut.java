package tw.gigradar.dto;

import java.math.BigDecimal;
import java.util.List;
import tw.gigradar.model.Product;

public record ProductOut(Integer id, Integer performerId, String name, String description, BigDecimal price,
                         int stock, String imageUrl, boolean active, List<String> imageUrls, List<ProductOptionOut> options) {

    public record ProductOptionOut(Integer id, String name, BigDecimal price, int stock, boolean active) {}

    public static ProductOut from(Product p) {
        List<String> images = p.getImageUrls().isEmpty() && p.getImageUrl() != null
                ? List.of(p.getImageUrl())
                : List.copyOf(p.getImageUrls());
        return new ProductOut(p.getId(), p.getPerformer().getId(), p.getName(), p.getDescription(), p.getPrice(),
                p.getStock(), images.isEmpty() ? null : images.get(0), p.isActive(), images,
                p.getOptions().stream().filter(option -> option.isActive()).map(option -> new ProductOptionOut(
                        option.getId(), option.getName(), option.getPrice(), option.getStock(), option.isActive())).toList());
    }
}

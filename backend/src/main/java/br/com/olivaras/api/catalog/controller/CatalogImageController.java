package br.com.olivaras.api.catalog.controller;

import br.com.olivaras.api.catalog.service.CatalogImageStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/lojaolivaras/api/catalogo/imagens")
@Tag(name = "Catálogo")
public class CatalogImageController {
    private static final MediaType WEBP = MediaType.parseMediaType("image/webp");
    private final CatalogImageStorage images;

    public CatalogImageController(CatalogImageStorage images) {
        this.images = images;
    }

    @GetMapping("/{id}.{extension:jpg|png}")
    @Operation(summary = "Exibe uma imagem local cadastrada no estoque")
    public ResponseEntity<Resource> image(@PathVariable UUID id, @PathVariable String extension) {
        MediaType type = "png".equals(extension) ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return response(images.load(id, extension), type);
    }

    @GetMapping("/fixas/catalogo/{slug:[a-z0-9-]+}/{number:0[1-3]}.webp")
    @Operation(summary = "Exibe uma imagem do catálogo inicial")
    public ResponseEntity<Resource> initialImage(@PathVariable String slug, @PathVariable String number) {
        return response(images.loadFixed("catalogo/" + slug + "/" + number + ".webp"), WEBP);
    }

    @GetMapping("/fixas/personalizadas/{name:varinha-[0-9][0-9]}.webp")
    @Operation(summary = "Exibe uma arte usada para as varinhas do teste")
    public ResponseEntity<Resource> personalImage(@PathVariable String name) {
        return response(images.loadFixed("personalizadas/" + name + ".webp"), WEBP);
    }

    private ResponseEntity<Resource> response(Resource image, MediaType type) {
        return ResponseEntity.ok().contentType(type)
                .cacheControl(CacheControl.maxAge(30, TimeUnit.DAYS).cachePublic()).body(image);
    }
}

package br.com.olivaras.api.admin;

import br.com.olivaras.api.order.dto.OrderAddressResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

@Service
public class ShippingLabelPdfService {
    private static final float PAGE_WIDTH = 100 * 72 / 25.4f;
    private static final float PAGE_HEIGHT = 150 * 72 / 25.4f;
    private static final float MARGIN = 18;

    public byte[] create(UUID id, OrderAddressResponse address) {
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        String cep = address.zipCode().replaceFirst("(\\d{5})(\\d{3})", "$1-$2");
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(PAGE_WIDTH, PAGE_HEIGHT));
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.addRect(MARGIN / 2, MARGIN / 2, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - MARGIN);
                content.stroke();
                float y = write(content, bold, 16, PAGE_HEIGHT - 35, "Magia Olivaras");
                y = write(content, regular, 9, y - 2, "Pedido " + id);
                y = write(content, bold, 10, y - 15, "DESTINATÁRIO");
                y = writeAddress(content, bold, regular, y, address);
                write(content, bold, 15, y - 8, "CEP " + cep);
            }
            document.save(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Não foi possível gerar a etiqueta de envio", exception);
        }
    }

    private float writeAddress(PDPageContentStream content, PDType1Font bold, PDType1Font regular, float y,
                               OrderAddressResponse address) throws IOException {
        List<String> lines = new ArrayList<>(4);
        lines.add(address.street() + ", " + address.number());
        if (address.complement() != null && !address.complement().isBlank()) lines.add(address.complement());
        lines.add(address.district());
        lines.add(address.city() + "/" + address.state());

        int size = 11;
        while (size > 7) {
            int height = wrap(bold, size + 2, address.recipient()).size() * (size + 6);
            for (String line : lines) height += wrap(regular, size, line).size() * (size + 4);
            if (height + 15 < y - MARGIN) break;
            size--;
        }
        y = write(content, bold, size + 2, y - 3, address.recipient()) - 4;
        for (String line : lines) y = write(content, regular, size, y, line);
        return y;
    }

    private float write(PDPageContentStream content, PDType1Font font, int size, float y, String value)
            throws IOException {
        for (String line : wrap(font, size, value)) {
            content.beginText();
            content.setFont(font, size);
            content.newLineAtOffset(MARGIN, y);
            content.showText(line);
            content.endText();
            y -= size + 4;
        }
        return y;
    }

    private List<String> wrap(PDType1Font font, int size, String value) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        float width = 0;
        for (int codePoint : value.replaceAll("\\s+", " ").strip().codePoints().toArray()) {
            String character = Character.toString(codePoint);
            float advance;
            try {
                advance = font.getStringWidth(character) * size / 1_000;
            } catch (IllegalArgumentException unsupportedCharacter) {
                character = "?";
                advance = font.getStringWidth(character) * size / 1_000;
            }
            if (width + advance > PAGE_WIDTH - MARGIN * 2) {
                lines.add(line.toString().stripTrailing());
                line.setLength(0);
                width = 0;
            }
            if (line.isEmpty() && character.isBlank()) continue;
            line.append(character);
            width += advance;
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }
}

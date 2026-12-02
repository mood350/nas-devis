package com.nasimmobilier.devis.documents.infrastructure;

import com.nasimmobilier.devis.configuration.CompanyProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

/** Logo PNG de l'entreprise ; son absence n'empeche pas l'export. */
@Component
@RequiredArgsConstructor
@Slf4j
public class LogoProvider {

    private final CompanyProperties company;

    /** Logo tres pale (10 % d'opacite) pour le filigrane du PDF : OpenHTMLtoPDF ne gere pas `opacity`. */
    public Optional<byte[]> watermark() {
        return bytes().flatMap(b -> {
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                BufferedImage src = ImageIO.read(new ByteArrayInputStream(b));
                if (src == null) return Optional.empty();
                BufferedImage faded = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = faded.createGraphics();
                g.setComposite(AlphaComposite.SrcOver.derive(0.10f));
                g.drawImage(src, 0, 0, null);
                g.dispose();
                ImageIO.write(faded, "png", out);
                return Optional.of(out.toByteArray());
            } catch (IOException e) {
                log.warn("Filigrane impossible : {}", e.getMessage());
                return Optional.empty();
            }
        });
    }

    public Optional<byte[]> bytes() {
        try {
            if (company.logo() == null || !company.logo().exists()) return Optional.empty();
            return Optional.of(company.logo().getContentAsByteArray());
        } catch (IOException e) {
            log.warn("Logo illisible : {}", e.getMessage());
            return Optional.empty();
        }
    }
}

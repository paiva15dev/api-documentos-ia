package dev.paiva.docs.document;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Abre o PDF de forma defensiva, conta as páginas e extrai o texto. */
@Component
class PdfInspector {

    /** Erro que não adianta tentar de novo: o arquivo em si é o problema. */
    static class InvalidPdfException extends RuntimeException {
        InvalidPdfException(String message) {
            super(message);
        }
    }

    /**
     * Resultado da leitura.
     *
     * @param scanned true quando o PDF quase não tem texto (provavelmente páginas
     *                escaneadas). Nesse caso bytes traz o arquivo, para a IA ler as imagens.
     * @param pageTexts o texto de cada página, na ordem (para a busca dentro do PDF).
     */
    record PdfContent(int pages, String text, boolean scanned, byte[] bytes, List<String> pageTexts) {
    }

    /** Abaixo disso, por página, consideramos que o PDF é escaneado. */
    private static final int MIN_CHARS_PER_PAGE = 20;

    private final int maxPages;

    PdfInspector(@Value("${app.documents.max-pages:1000}") int maxPages) {
        this.maxPages = maxPages;
    }

    PdfContent read(InputStream content) {
        Path tmp = null;
        try {
            // Copia para um arquivo temporário: o PDFBox lê dali sob demanda em vez de
            // carregar tudo na memória, o que importa com vários workers em paralelo.
            tmp = Files.createTempFile("doc-", ".pdf");
            try (content) {
                Files.copy(content, tmp, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                // Falha lendo do storage: provavelmente temporária, vale tentar de novo.
                throw new UncheckedIOException(e);
            }
            try (PDDocument pdf = Loader.loadPDF(tmp.toFile())) {
                int pages = pdf.getNumberOfPages();
                if (pages == 0) {
                    throw new InvalidPdfException("O PDF não tem páginas");
                }
                if (pages > maxPages) {
                    throw new InvalidPdfException("O PDF tem " + pages + " páginas; o limite é " + maxPages
                            + " (ajustável com MAX_PAGES)");
                }
                // Uma página por vez, para saber em que página cada palavra está.
                var stripper = new PDFTextStripper();
                List<String> pageTexts = new ArrayList<>(pages);
                for (int p = 1; p <= pages; p++) {
                    stripper.setStartPage(p);
                    stripper.setEndPage(p);
                    pageTexts.add(stripper.getText(pdf));
                }
                var text = String.join("", pageTexts).strip();
                long visible = text.codePoints().filter(c -> !Character.isWhitespace(c)).count();
                if (visible < (long) MIN_CHARS_PER_PAGE * pages) {
                    return new PdfContent(pages, text, true, Files.readAllBytes(tmp), List.of());
                }
                return new PdfContent(pages, text, false, null, pageTexts);
            } catch (InvalidPasswordException e) {
                throw new InvalidPdfException("O PDF está protegido por senha");
            } catch (IOException e) {
                throw new InvalidPdfException("O PDF está corrompido ou não pôde ser lido");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // o sistema limpa a pasta temporária depois
                }
            }
        }
    }
}

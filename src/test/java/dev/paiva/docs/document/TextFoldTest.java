package dev.paiva.docs.document;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TextFoldTest {

    @Test
    void tiraAcentoEMaiusculaSemMudarOTamanho() {
        String original = "AÇÃO judicial: Ministério\nPúblico";
        String folded = TextFold.fold(original);
        assertThat(folded).isEqualTo("acao judicial: ministerio publico");
        assertThat(folded).hasSameSizeAs(original);
    }

    @Test
    void buscaJuntaEspacos() {
        assertThat(TextFold.foldQuery("  Multa   POR\tatraso ")).isEqualTo("multa por atraso");
    }

    @Test
    void trechoDestacaAOcorrenciaCertaEMarcaOsCortes() {
        String content = "Início. " + "palavra ".repeat(60) + "Cláusula de MULTA aqui. " + "fim ".repeat(60)
                + "Outra multa no fim.";
        String folded = TextFold.fold(content);

        String primeira = PageFinder.snippet(content, folded, "multa", 0);
        assertThat(primeira).contains("Cláusula de \u0002MULTA\u0003 aqui").startsWith("… ").endsWith(" …");

        String segunda = PageFinder.snippet(content, folded, "multa", 1);
        assertThat(segunda).contains("Outra \u0002multa\u0003 no fim.").doesNotEndWith("…");
    }
}

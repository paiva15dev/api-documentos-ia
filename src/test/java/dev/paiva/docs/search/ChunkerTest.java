package dev.paiva.docs.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChunkerTest {

    @Test
    void textoCurtoViraUmTrecho() {
        assertThat(new Chunker(1000, 200).split("  Um texto curto.  ")).containsExactly("Um texto curto.");
    }

    @Test
    void textoLongoViraTrechosComSobreposicaoSemCortarPalavras() {
        var sb = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            sb.append("Frase número ").append(i).append(" do documento. ");
        }
        var chunks = new Chunker(1000, 200).split(sb.toString());

        assertThat(chunks).hasSizeGreaterThan(5);
        assertThat(chunks).allSatisfy(c -> assertThat(c.length()).isLessThanOrEqualTo(1000));
        // Corta em fim de frase sempre que dá.
        assertThat(chunks.subList(0, chunks.size() - 1)).allSatisfy(c -> assertThat(c).endsWith("."));
        // Sobreposição: o começo de um trecho aparece no fim do anterior.
        String inicioDoSegundo = chunks.get(1).substring(0, 30);
        assertThat(chunks.get(0)).contains(inicioDoSegundo);
        // Nenhum trecho começa no meio de uma palavra.
        assertThat(chunks).allSatisfy(c -> assertThat(c).matches("^(Frase|número|\\d|do|documento).*(?s)"));
    }

    @Test
    void textoVazioNaoGeraTrechos() {
        assertThat(new Chunker(1000, 200).split("   \n\n ")).isEmpty();
    }
}

package dev.paiva.docs.search;

import java.util.ArrayList;
import java.util.List;

/**
 * Divide o texto em trechos de tamanho parecido, com sobreposição.
 *
 * Por que dividir? Um vetor só para um documento de 50 páginas "dilui" o significado:
 * a cláusula de multa some no meio do resto. Trechos menores deixam a busca apontar
 * o pedaço certo. A sobreposição evita que uma frase cortada ao meio fique sem
 * contexto nos dois trechos.
 */
public final class Chunker {

    private final int size;
    private final int overlap;

    public Chunker(int size, int overlap) {
        if (overlap >= size) {
            throw new IllegalArgumentException("overlap precisa ser menor que size");
        }
        this.size = size;
        this.overlap = overlap;
    }

    public List<String> split(String text) {
        var clean = text.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n{2,}", "\n\n").strip();
        var chunks = new ArrayList<String>();
        int start = 0;
        while (start < clean.length()) {
            int end = Math.min(clean.length(), start + size);
            if (end < clean.length()) {
                end = breakPoint(clean, start, end);
            }
            var chunk = clean.substring(start, end).strip();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            if (end >= clean.length()) {
                break;
            }
            // Recua "overlap" caracteres, mas sempre avança, e começa numa palavra inteira.
            int next = Math.max(start + 1, end - overlap);
            while (next < end && !Character.isWhitespace(clean.charAt(next - 1))) {
                next++;
            }
            start = next;
        }
        return chunks;
    }

    /** Prefere cortar em fim de parágrafo, depois fim de frase, depois espaço. */
    private int breakPoint(String text, int start, int end) {
        int min = start + size / 2;
        for (String sep : new String[] { "\n\n", ". ", "\n", " " }) {
            int i = text.lastIndexOf(sep, end - sep.length());
            if (i >= min) {
                return i + sep.length();
            }
        }
        return end;
    }
}

package dev.paiva.docs.document;

import java.text.Normalizer;

/**
 * Deixa o texto em minúsculas e sem acentos, trocando cada caractere por EXATAMENTE um
 * caractere. "Ação" vira "acao" (4 caracteres nos dois). Assim, a posição em que a busca
 * acha a palavra no texto "dobrado" é a mesma posição no texto original, e dá para
 * recortar e destacar o trecho certo.
 */
final class TextFold {

    private TextFold() {
    }

    static String fold(String text) {
        var out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            out.append(foldChar(text.charAt(i)));
        }
        return out.toString();
    }

    /** Busca do usuário: dobrada e com espaços repetidos reduzidos a um. */
    static String foldQuery(String query) {
        return fold(query.strip().replaceAll("\\s+", " "));
    }

    private static char foldChar(char c) {
        if (Character.isWhitespace(c)) {
            return ' ';
        }
        if (c < 128) {
            return Character.toLowerCase(c);
        }
        // NFD separa a letra do acento ("é" -> "e" + "´"); ficamos só com a letra.
        String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        return Character.toLowerCase(d.isEmpty() ? c : d.charAt(0));
    }
}

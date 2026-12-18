package dev.paiva.docs.search;

final class Vectors {

    private Vectors() {
    }

    /** Formato texto do pgvector: [0.1,0.2,...]. */
    static String literal(float[] v) {
        var sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}

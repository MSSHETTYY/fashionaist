package ai.fashionaist.shared;

/** pgvector literal formatting. Vectors are bound as text and cast with {@code CAST(? AS vector)}. */
public final class Vectors {

    private Vectors() {
    }

    public static String literal(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}

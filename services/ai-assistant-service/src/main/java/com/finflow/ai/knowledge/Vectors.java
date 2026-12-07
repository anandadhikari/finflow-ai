package com.finflow.ai.knowledge;

/** pgvector's text representation of a vector: {@code [0.1,0.2,...]}. */
final class Vectors {

    private Vectors() {
    }

    static String toLiteral(float[] vector) {
        StringBuilder literal = new StringBuilder(vector.length * 8 + 2).append('[');
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                literal.append(',');
            }
            literal.append(Float.toString(vector[index]));
        }
        return literal.append(']').toString();
    }
}

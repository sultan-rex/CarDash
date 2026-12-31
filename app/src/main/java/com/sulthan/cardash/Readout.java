package com.sulthan.cardash;

import java.util.Locale;

/** The text for a changing number. It is only rebuilt when the digits shown change, not on every animation frame. */
final class Readout {
    private long last = Long.MIN_VALUE;
    private String text = "--";

    String of(float value, int decimals) {
        if (Float.isNaN(value)) return "--";
        long key = Math.round(value * Math.pow(10, decimals));
        if (key != last) {
            last = key;
            text = decimals == 0 ? Long.toString(key) : String.format(Locale.US, "%." + decimals + "f", value);
        }
        return text;
    }
}

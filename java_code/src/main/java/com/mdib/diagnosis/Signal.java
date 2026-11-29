package com.mdib.diagnosis;

/**
 * One piece of evidence for the diagnosis.
 *
 * @param key       stable identifier stored in {@code diagnoses.signals_json}
 * @param title     human-readable name
 * @param fired     true = points to poisoning, false = consistent with a clean image,
 *                  null = could not be measured (e.g. no similar image indexed yet)
 * @param value     the measured number (NaN if not measured)
 * @param threshold the value at which the signal fires (NaN if not applicable)
 * @param weight    contribution to the evidence score when fired
 * @param detail    one-sentence explanation of what was measured
 */
public record Signal(String key, String title, Boolean fired, double value, double threshold,
                     double weight, String detail) {

    public boolean isFired() {
        return Boolean.TRUE.equals(fired);
    }

    public boolean isAvailable() {
        return fired != null;
    }
}

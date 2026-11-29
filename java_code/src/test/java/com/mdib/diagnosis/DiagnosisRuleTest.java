package com.mdib.diagnosis;

import com.mdib.diagnosis.DiagnosisRule.Decision;
import com.mdib.diagnosis.DiagnosisRule.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosisRuleTest {

    private static Signal s(String key, Boolean fired, double weight) {
        return new Signal(key, key, fired, 1.0, 1.0, weight, "");
    }

    @Test
    void twoFiredSignalsMeanPoisoned() {
        Verdict v = DiagnosisRule.decide(List.of(s("cluster", true, 0.45), s("blur", true, 0.40), s("hf", false, 0.15)));
        assertEquals(Decision.POISONED, v.decision());
        assertEquals(0.85, v.score(), 1e-9);
        assertEquals(2, v.fired());
        assertEquals(3, v.available());
    }

    @Test
    void oneFiredSignalIsOnlySuspicious() {
        Verdict v = DiagnosisRule.decide(List.of(s("cluster", false, 0.45), s("blur", false, 0.40), s("hf", true, 0.15)));
        assertEquals(Decision.SUSPICIOUS, v.decision());
        assertEquals(0.15, v.score(), 1e-9);
        assertTrue(v.reason().contains("at least two"));
    }

    @Test
    void noFiredSignalIsClean() {
        Verdict v = DiagnosisRule.decide(List.of(s("cluster", false, 0.45), s("blur", false, 0.40), s("hf", null, 0.15)));
        assertEquals(Decision.CLEAN, v.decision());
        assertEquals(0.0, v.score(), 1e-9);
        assertEquals(2, v.available());
    }

    @Test
    void unmeasuredSignalsNeverFire() {
        Verdict v = DiagnosisRule.decide(List.of(s("cluster", null, 0.45), s("blur", null, 0.40), s("hf", null, 0.15)));
        assertEquals(Decision.CLEAN, v.decision());
        assertEquals(0, v.available());
        assertTrue(v.reason().startsWith("No signal could be measured"));
    }

    @Test
    void scoreIsCappedAtOne() {
        Verdict v = DiagnosisRule.decide(List.of(s("a", true, 0.7), s("b", true, 0.7)));
        assertEquals(1.0, v.score(), 1e-9);
    }

    @Test
    void defaultThresholdsMatchTheDocumentedCalibration() {
        DiagnosisRule.Thresholds t = DiagnosisRule.Thresholds.defaults();
        assertEquals(0.70, t.clusterMinSimilarity(), 1e-9);
        assertEquals(0.75, t.nearDuplicateSimilarity(), 1e-9);
    }
}

package atri.palaash.jforge.hardware;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HardwareMatrixTest {

    @Test void noEntryClaimsVerificationWithoutEvidence() {
        for (HardwareMatrix.Entry entry : HardwareMatrix.all()) {
            assertFalse(entry.notes() == null || entry.notes().isBlank(),
                    entry.gpu() + " must say what evidence exists");
            if ("verified".equals(entry.status())) {
                assertTrue(entry.notes().toLowerCase().contains("ci")
                                || entry.notes().toLowerCase().contains("run")
                                || entry.notes().toLowerCase().contains("test"),
                        entry.gpu() + " is marked verified without a run/test reference");
            }
        }
    }

    @Test void summaryCoversEveryEntry() {
        assertEquals(HardwareMatrix.all().size(), HardwareMatrix.summary().size());
        assertEquals(HardwareMatrix.all().stream().filter(e -> "verified".equals(e.status())).count(),
                HardwareMatrix.verifiedCount());
    }
}

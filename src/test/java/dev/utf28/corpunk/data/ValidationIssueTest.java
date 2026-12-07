package dev.utf28.corpunk.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code formatted()} is the whole player-visible half of B1: the acceptance for this milestone is that a
 * broken pack prints {@code [CORPUNK-A0009]} in chat, and a grep-able code plus a pointer is the only
 * reason a pack author will ever fix the file instead of muting the mod.
 */
class ValidationIssueTest {

    @Test
    void chatLineCarriesCodeSourcePointerThenReason() {
        ValidationIssue issue = ValidationIssue.error("A" + JsonCodes.UNKNOWN_REFERENCE, "corpunk:zombie",
                "/parts/0/shape/ref", "'corpunk:arm_left' is not a limb_shape this server knows");

        assertEquals("[CORPUNK-A0009] corpunk:zombie @ /parts/0/shape/ref - 'corpunk:arm_left' is not a"
                + " limb_shape this server knows", issue.formatted());
    }

    @Test
    void aRootLevelProblemPrintsWithoutAnEmptyPointer() {
        ValidationIssue issue = ValidationIssue.error("S" + JsonCodes.MISSING, "corpunk:arm_left", "",
                "none of layers / cells / boxes is present");

        assertFalse(issue.formatted().contains(" @ "), "a bare separator is noise where there is no path: "
                + issue.formatted());
        assertTrue(issue.formatted().startsWith("[CORPUNK-S0001] corpunk:arm_left - "));
    }

    @Test
    void onlyErrorsBlockTheFile() {
        assertTrue(ValidationIssue.error("A0000", "x", "", "bad").blocks());
        assertFalse(ValidationIssue.warn("A0012", "x", "", "clamped").blocks());
        assertFalse(new ValidationIssue("A0002", ValidationIssue.Severity.INFO, "x", "", "noted").blocks());
    }

    @Test
    void codesStayOneLetterPlusFourDigitsSoTheyAreGreppableAndBounded() {
        for (String code : new String[]{"A" + JsonCodes.MALFORMED, "S" + JsonCodes.OVERRIDDEN,
                "A" + JsonCodes.CYCLE}) {
            assertTrue(code.matches("[A-Z]\\d{4}"), code);
        }
        assertEquals("0000", JsonCodes.MALFORMED, "0000 must stay the catch-all because it is what an"
                + " unclassified failure reports as");
    }
}

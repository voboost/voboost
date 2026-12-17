package ru.voboost.ui.qinggan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Construction contract: OEM binding must never win over the last pre-draw reconciliation. */
final class OutingFrameOrderingTest {
    @Test
    void oemBindingCannotExposeTipAndLayoutCancellationSettlesOnNextFrame() {
        final boolean[] tipVisible = {true}; // OEM executeBindings before pre-draw.
        final boolean[] pendingLayout = {false};
        Runnable reconciliation =
                new Runnable() {
                    @Override
                    public void run() {
                        if (tipVisible[0]) {
                            tipVisible[0] = false;
                            pendingLayout[0] = true;
                        }
                    }
                };
        java.util.function.BooleanSupplier layout =
                new java.util.function.BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return pendingLayout[0];
                    }
                };
        assertFalse(HookVehicleSetting.allowFrame(reconciliation, layout));
        assertFalse(tipVisible[0]);
        pendingLayout[0] = false; // Next native measure/layout traversal.
        assertTrue(HookVehicleSetting.allowFrame(reconciliation, layout));
        tipVisible[0] = true; // A later OEM binding may set VISIBLE again.
        assertFalse(HookVehicleSetting.allowFrame(reconciliation, layout));
        assertFalse(tipVisible[0]);
        pendingLayout[0] = false;
        assertTrue(HookVehicleSetting.allowFrame(reconciliation, layout));
    }
}

package ru.voboost.voyemu;

import java.io.IOException;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.opentest4j.TestAbortedException;

/** Supplies a session already started by the emulator lifecycle. */
public final class EmulatorFixture implements ParameterResolver, BeforeEachCallback {
    private record Inputs(EmulatorPreparation session, EmulatorPreparation.Candidate previous) {}

    static final class Blocked extends TestAbortedException {
        private static final long serialVersionUID = 1L;

        Blocked(IOException cause) {
            super(cause.getMessage(), cause);
        }
    }

    /** Marks a missing fixture capability before a case performs any dependent action. */
    public static RuntimeException blocked(String reason) {
        return new Blocked(new IOException(reason));
    }

    private static final ThreadLocal<Inputs> INPUTS = new ThreadLocal<>();

    static void bind(EmulatorPreparation session, EmulatorPreparation.Candidate previous) {
        INPUTS.set(new Inputs(session, previous));
    }

    static void unbind() {
        INPUTS.remove();
    }

    @Override public void beforeEach(ExtensionContext context) {
        Inputs inputs = INPUTS.get();
        if (inputs == null) return;
        try {
            inputs.session().run.requireTestReady();
        } catch (IOException unavailable) {
            throw new Blocked(unavailable);
        }
    }

    @Override public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
        Class<?> type = parameter.getParameter().getType();
        return type == EmulatorPreparation.class || type == EmulatorPreparation.Candidate.class;
    }

    @Override public Object resolveParameter(ParameterContext parameter, ExtensionContext context) {
        Inputs inputs = INPUTS.get();
        if (inputs == null) return null;
        return parameter.getParameter().getType() == EmulatorPreparation.class ? inputs.session() : inputs.previous();
    }
}

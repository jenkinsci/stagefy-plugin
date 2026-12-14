package io.jenkins.plugins.stagefy;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import org.jenkinsci.plugins.structs.SymbolLookup;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** Looks up the Pipeline steps the {@code step:} directive may call, the way the Pipeline DSL resolves a name. */
@Restricted(NoExternalUse.class)
public final class PipelineSteps {
    private PipelineSteps() {}

    /**
     * Whether the Pipeline step called {@code name} takes a block, or {@code null} when no step is registered under
     * that name. Covers steps with their own function name ({@code dir}, {@code echo}) and symbols that the DSL runs
     * through a metastep ({@code archiveArtifacts}, {@code junit}).
     */
    @CheckForNull
    public static Boolean takesBlock(String name) {
        StepDescriptor step = StepDescriptor.byFunctionName(name);
        if (step != null) {
            return step.takesImplicitBlockArgument();
        }
        for (StepDescriptor meta : StepDescriptor.allMeta()) {
            Class<?> type = meta.getMetaStepArgumentType();
            if (type != null && SymbolLookup.get().findDescriptor(type, name) != null) {
                return meta.takesImplicitBlockArgument();
            }
        }
        return null;
    }
}

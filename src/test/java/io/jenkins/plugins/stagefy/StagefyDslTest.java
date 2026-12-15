package io.jenkins.plugins.stagefy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import hudson.Functions;
import hudson.model.Result;
import hudson.tasks.Fingerprinter;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

@WithJenkins
class StagefyDslTest {

    private JenkinsRule j;

    @BeforeEach
    void setUp(JenkinsRule rule) {
        j = rule;
        assumeFalse(Functions.isWindows(), "tests rely on a POSIX shell");
    }

    private WorkflowRun run(String yaml, String stage) throws Exception {
        return run(yaml, stage, "");
    }

    private WorkflowRun run(String yaml, String stage, String prelude) throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node {\n" + prelude + "writeFile file: 'Jenkins.yml', text: '''" + yaml + "'''\n"
                        + "stagefy.run('Jenkins.yml', '" + stage + "')\n}",
                true));
        return job.scheduleBuild2(0).get();
    }

    private void assertLog(WorkflowRun run, String text) throws Exception {
        assertTrue(JenkinsRule.getLog(run).contains(text), "log should contain: " + text);
    }

    @Test
    void stepsStageRunsShell() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - sh: \"echo hello-stagefy\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "hello-stagefy");
    }

    @Test
    void envBlockIsApplied() throws Exception {
        WorkflowRun run = run("build:\n  env:\n    FOO: bar\n  steps:\n    - sh: \"echo foo=$FOO\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "foo=bar");
    }

    @Test
    void whenFalseSkipsSteps() throws Exception {
        WorkflowRun run = run("build:\n  when: \"false\"\n  steps:\n    - sh: \"echo should-not-run\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertFalse(JenkinsRule.getLog(run).contains("should-not-run"));
    }

    @Test
    void whenUnquotedFalseSkipsSteps() throws Exception {
        WorkflowRun run = run("build:\n  when: false\n  steps:\n    - sh: \"echo should-not-run\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertFalse(JenkinsRule.getLog(run).contains("should-not-run"));
    }

    @Test
    void whenUnquotedTrueRunsSteps() throws Exception {
        WorkflowRun run = run("build:\n  when: true\n  steps:\n    - sh: \"echo should-run\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "should-run");
    }

    @Test
    void whenNonScalarFailsClearly() throws Exception {
        WorkflowRun run = run("build:\n  when:\n    - false\n  steps:\n    - sh: \"echo should-not-run\"\n", "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "when on stage 'build' must be a boolean or a Groovy expression string");
    }

    @Test
    void templateStepSubstitutesArguments() throws Exception {
        String yaml = "greet:\n  template:\n    arguments: [name]\n  steps:\n    - sh: \"echo hi-{name}\"\n"
                + "build:\n  steps:\n    - template: greet\n      name: world\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "hi-world");
    }

    @Test
    void iteratedStagesOverList() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [target]\n  steps:\n    - sh: \"echo target-{target}\"\n"
                + "all:\n  stages:\n    - iterated:\n        template: tpl\n        over: [a, b]\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "target-a");
        assertLog(run, "target-b");
        assertLog(run, "tpl_a");
        assertLog(run, "tpl_b");
    }

    @Test
    void iteratedOverEnvVariable() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [target]\n  steps:\n    - sh: \"echo target-{target}\"\n"
                + "all:\n  stages:\n    - iterated:\n        template: tpl\n        over: env.TARGETS\n";
        WorkflowRun run = run(yaml, "all", "env.TARGETS = 'x, y'\n");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "target-x");
        assertLog(run, "target-y");
    }

    @Test
    void parallelIteratedStages() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [target]\n  steps:\n    - sh: \"echo par-{target}\"\n"
                + "all:\n  parallels:\n    - iterated:\n        template: tpl\n        over: [a, b]\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "par-a");
        assertLog(run, "par-b");
    }

    @Test
    void sequentialStagesReferenceOtherStages() throws Exception {
        String yaml = "one:\n  steps:\n    - sh: \"echo step-one\"\n"
                + "two:\n  steps:\n    - sh: \"echo step-two\"\n"
                + "all:\n  stages:\n    - one\n    - two\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "step-one");
        assertLog(run, "step-two");
    }

    @Test
    void useDirectiveRunsReferencedStage() throws Exception {
        String yaml = "lib:\n  steps:\n    - sh: \"echo from-lib\"\n"
                + "build:\n  steps:\n    - use: lib from Jenkins.yml\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "from-lib");
    }

    @Test
    void yamlIsParsedOncePerRun() throws Exception {
        String yaml = "lib:\n  steps:\n    - sh: \"echo marker-old\"\n"
                + "build:\n  steps:\n    - sh: \"sed -i s/marker-old/marker-new/ Jenkins.yml\"\n"
                + "    - use: lib from Jenkins.yml\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertFalse(JenkinsRule.getLog(run).contains("\nmarker-new"), "edited file must not be re-read");
        assertLog(run, "marker-old");
    }

    @Test
    void yamlGeneratedDuringRunIsReadOnFirstUse() throws Exception {
        String yaml = "build:\n  steps:\n    - sh: \"echo 'gen:\\\\n  steps:\\\\n    - sh: echo gen-ran' > gen.yml\"\n"
                + "    - use: gen from gen.yml\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "gen-ran");
    }

    @Test
    void missingStageFails() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - sh: \"true\"\n", "nope");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Stage 'nope' not found");
    }

    @Test
    void templateCannotRunDirectly() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [a]\n  steps:\n    - sh: \"true\"\n";
        WorkflowRun run = run(yaml, "tpl");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "cannot be executed directly");
    }

    @Test
    void missingTemplateArgumentFails() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [name]\n  steps:\n    - sh: \"true\"\n"
                + "build:\n  steps:\n    - template: tpl\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "requires argument 'name'");
    }

    @Test
    void circularStageReferenceFails() throws Exception {
        String yaml = "a:\n  stages:\n    - b\nb:\n  stages:\n    - a\n";
        WorkflowRun run = run(yaml, "a");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Circular Loop");
    }

    @Test
    void unknownStepDirectiveFails() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - bogus: x\n", "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Unknown step directive 'bogus'");
    }

    @Test
    void stageWithoutKindFails() throws Exception {
        WorkflowRun run = run("build:\n  env:\n    A: b\n", "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "has no 'stages', 'parallels', or 'steps' key");
    }

    @Test
    void envReferenceIsSubstituted() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - sh: \"echo val=${env.MYVAR}\"\n", "build", "env.MYVAR = 'hello'\n");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "val=hello");
    }

    @Test
    void envValueIsNotExecutedAsShell() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - sh: 'echo val=\"${env.MYVAR}\"'\n", "build",
                "env.MYVAR = 'x\"; echo INJECTED-MARKER; echo \"'\n");
        j.assertBuildStatusSuccess(run);
        assertFalse(JenkinsRule.getLog(run).contains("\nINJECTED-MARKER"), "value must not run as shell");
    }

    @Test
    void stepStyleCallWorksWithoutRunMethod() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node {\nwriteFile file: 'Jenkins.yml', text: \'\'\'build:\n  steps:\n    - sh: \"echo step-style-ok\"\n\'\'\'\n"
                        + "stagefy file: 'Jenkins.yml', stage: 'build'\n}",
                true));
        WorkflowRun run = job.scheduleBuild2(0).get();
        j.assertBuildStatusSuccess(run);
        assertLog(run, "step-style-ok");
    }

    @Test
    void stepStyleCallWorksInDeclarativePipeline() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "pipeline {\n  agent any\n  stages {\n    stage('Setup') {\n      steps {\n"
                        + "        writeFile file: 'Jenkins.yml', text: \'\'\'build:\n  steps:\n    - sh: \"echo declarative-ok\"\n\'\'\'\n"
                        + "        stagefy file: 'Jenkins.yml', stage: 'build'\n"
                        + "      }\n    }\n  }\n}",
                true));
        WorkflowRun run = job.scheduleBuild2(0).get();
        j.assertBuildStatusSuccess(run);
        assertLog(run, "declarative-ok");
    }

    @Test
    void batPowershellAndPwshAreKnownDirectives() throws Exception {
        for (String key : new String[] {"bat", "powershell", "pwsh"}) {
            WorkflowRun run = run("build:\n  steps:\n    - " + key + ": \"echo x\"\n", "build");
            assertFalse(JenkinsRule.getLog(run).contains("Unknown step directive"), key);
        }
    }

    @Test
    void stageEnterIsLoggedToConsole() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - sh: \"true\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "Stage ENTER: build");
    }

    @Test
    void stageNameContainingFromIsNotSplit() throws Exception {
        String yaml = "deploy_from_s3:\n  steps:\n    - sh: \"echo ran-s3\"\n"
                + "all:\n  stages:\n    - deploy_from_s3\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "ran-s3");
    }

    @Test
    void parallelStageNameContainingFromIsNotSplit() throws Exception {
        String yaml = "deploy_from_s3:\n  steps:\n    - sh: \"echo ran-s3\"\n"
                + "all:\n  parallels:\n    - deploy_from_s3\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "ran-s3");
    }

    @Test
    void stageRefFromAnotherFileStillWorks() throws Exception {
        String yaml = "all:\n  stages:\n    - build from Jenkins.yml\nbuild:\n  steps:\n    - sh: \"echo ran-build\"\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "ran-build");
    }

    private static final String TARGET_TEMPLATE =
            "tpl:\n  template:\n    arguments: [target]\n  steps:\n    - sh: \"echo target-{target}\"\n";

    @Test
    void parallelTemplateEntrySubstitutesArguments() throws Exception {
        String yaml = TARGET_TEMPLATE + "all:\n  parallels:\n    - template: tpl\n      target: p1\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "target-p1");
        assertLog(run, "(tpl)");
    }

    @Test
    void sequentialTemplateEntrySubstitutesArguments() throws Exception {
        String yaml = TARGET_TEMPLATE + "all:\n  stages:\n    - template: tpl\n      target: s1\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "target-s1");
        assertLog(run, "(tpl)");
    }

    @Test
    void sameTemplateUsedTwiceGetsDistinctStageNames() throws Exception {
        String yaml = TARGET_TEMPLATE
                + "all:\n  stages:\n    - template: tpl\n      target: x\n    - template: tpl\n      target: y\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "(tpl)");
        assertLog(run, "(tpl_y)");
        assertLog(run, "target-x");
        assertLog(run, "target-y");
    }

    @Test
    void duplicateStageNameInStagesFails() throws Exception {
        String yaml = "one:\n  steps:\n    - sh: \"echo hi\"\nall:\n  stages:\n    - one\n    - one\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Duplicate stage name 'one' in stages block of 'all'");
    }

    @Test
    void duplicateStageNameInParallelsFails() throws Exception {
        String yaml = TARGET_TEMPLATE + "tpl_a:\n  steps:\n    - sh: \"echo hi\"\n"
                + "all:\n  parallels:\n    - iterated:\n        template: tpl\n        over: [a]\n    - tpl_a\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Duplicate stage name 'tpl_a' in parallels block of 'all'");
    }

    @Test
    void iteratedEntryInsideStepsStageExpandsInline() throws Exception {
        String yaml = TARGET_TEMPLATE
                + "all:\n  steps:\n    - iterated:\n        template: tpl\n        over: [a, b]\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "target-a");
        assertLog(run, "target-b");
    }

    @Test
    void iteratedMapItemsUseNameKeyAndBindKeys() throws Exception {
        String yaml = "tpl:\n  template:\n    arguments: [target, mode]\n  steps:\n    - sh: \"echo {target}-{mode}\"\n"
                + "all:\n  stages:\n    - iterated:\n        template: tpl\n        over:\n"
                + "          - {target: web, mode: fast, _name: first}\n          - {target: api, mode: slow}\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "web-fast");
        assertLog(run, "api-slow");
        assertLog(run, "(tpl_first)");
        assertLog(run, "(tpl_1)");
    }

    @Test
    void setenvExportsTopLevelEnvToBuild() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node {\nwriteFile file: 'Jenkins.yml', text: '''env:\n  FOO: bar\n  COUNT: 3\n'''\n"
                        + "stagefy.setenv('Jenkins.yml')\n"
                        + "sh 'echo foo=$FOO count=$COUNT'\n}",
                true));
        WorkflowRun run = job.scheduleBuild2(0).get();
        j.assertBuildStatusSuccess(run);
        assertLog(run, "foo=bar count=3");
    }

    @Test
    void stashStepStashesMatchingFiles() throws Exception {
        String yaml = "build:\n  steps:\n    - sh: \"echo hi > out.txt\"\n"
                + "    - stash:\n        name: art\n        includes: out.txt\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "Stashed 1 file(s)");
    }

    @Test
    void stashStepRejectsMissingNameAndUnknownKeys() throws Exception {
        WorkflowRun noName = run("build:\n  steps:\n    - stash:\n        includes: '*'\n", "build");
        j.assertBuildStatus(Result.FAILURE, noName);
        assertLog(noName, "stash requires 'name'");

        WorkflowRun badKey = run("build:\n  steps:\n    - stash:\n        name: a\n        bogus: 1\n", "build");
        j.assertBuildStatus(Result.FAILURE, badKey);
        assertLog(badKey, "Unknown stash option 'bogus'");
    }

    @Test
    void unstashRestoresFilesIntoAnotherDirectory() throws Exception {
        String yaml = "build:\n  steps:\n    - sh: \"echo payload-42 > out.txt\"\n"
                + "    - stash: { name: art, includes: out.txt }\n"
                + "    - sh: \"rm out.txt\"\n"
                + "    - unstash: art\n"
                + "    - sh: \"cat out.txt\"\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "payload-42");
    }

    @Test
    void unstashRequiresNameString() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - unstash: ''\n", "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "unstash requires a name");
    }

    @Test
    void nodeOnStepsStageRunsOnSeparateWorkspace() throws Exception {
        WorkflowRun run = run("build:\n  node: built-in\n  steps:\n    - sh: \"echo ws=$WORKSPACE\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "@2");
    }

    @Test
    void nodeOnStagesStageSharesOneWorkspaceAmongChildren() throws Exception {
        String yaml = "top:\n  node: built-in\n  stages:\n    - a\n    - b\n"
                + "a:\n  steps:\n    - sh: \"echo from-a > shared.txt\"\n"
                + "b:\n  steps:\n    - sh: \"cat shared.txt && echo ws=$WORKSPACE\"\n";
        WorkflowRun run = run(yaml, "top");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "from-a");
        assertLog(run, "@2");
    }

    @Test
    void nodeOnStagesStageIsNotAllocatedWhenWhenIsFalse() throws Exception {
        String yaml = "top:\n  when: \"false\"\n  node: no-such-label\n  stages:\n    - a\n"
                + "a:\n  steps:\n    - sh: \"echo should-not-run\"\n";
        WorkflowRun run = run(yaml, "top");
        j.assertBuildStatusSuccess(run);
        assertFalse(JenkinsRule.getLog(run).contains("should-not-run"));
    }

    @Test
    void stashMovesFilesBetweenStagesOnSeparateNodes() throws Exception {
        String yaml = "all:\n  stages:\n    - build\n    - deploy\n"
                + "build:\n  node: built-in\n  steps:\n    - sh: \"echo artifact-7 > out.txt\"\n"
                + "    - stash: { name: art, includes: out.txt }\n"
                + "deploy:\n  node: built-in\n  steps:\n    - unstash: art\n    - sh: \"cat out.txt\"\n";
        WorkflowRun run = run(yaml, "all");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "artifact-7");
    }

    @Test
    void genericStepCallsArchiveArtifactsWithMapArgs() throws Exception {
        String yaml = "build:\n  steps:\n    - sh: \"echo artifact-12 > out.txt\"\n"
                + "    - step:\n        name: archiveArtifacts\n"
                + "        args: { artifacts: out.txt, fingerprint: true }\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertTrue(run.getArtifacts().stream().anyMatch(a -> a.relativePath.equals("out.txt")), "out.txt archived");
        // fingerprint: true stays a YAML boolean, so the step records a fingerprint.
        assertTrue(run.getAction(Fingerprinter.FingerprintAction.class) != null, "fingerprint recorded");
    }

    @Test
    void genericStepRunsBlockStepWithScalarArg() throws Exception {
        String yaml = "build:\n  steps:\n    - step:\n        name: dir\n        args: sub\n        block:\n"
                + "          - sh: 'echo \"in-dir=$(basename \"$(pwd)\")\"'\n"
                + "          - step: { name: echo, args: nested-generic }\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "in-dir=sub");
        assertLog(run, "nested-generic");
    }

    @Test
    void genericStepPassesScalarArgs() throws Exception {
        String yaml = "build:\n  steps:\n    - step: { name: echo, args: hello-generic }\n"
                + "    - step:\n        name: timeout\n        args: 5\n        block:\n          - sh: \"echo timed\"\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "hello-generic");
        assertLog(run, "timed");
    }

    @Test
    void genericStepSubstitutesEnvAndTemplateArguments() throws Exception {
        String yaml = "greet:\n  template:\n    arguments: [who, where]\n  steps:\n"
                + "    - step: { name: echo, args: \"hello {who}\" }\n"
                + "    - step:\n        name: dir\n        args: \"{where}\"\n        block:\n"
                + "          - step: { name: writeFile, args: { file: who.txt, text: \"{who}\" } }\n"
                + "          - sh: 'echo \"$(basename \"$(pwd)\")=$(cat who.txt)\"'\n"
                + "build:\n  env:\n    WHO: env-world\n  steps:\n"
                + "    - step: { name: echo, args: \"hi ${env.WHO}\" }\n"
                + "    - step: { name: writeFile, args: { file: env.txt, text: \"${env.WHO}\" } }\n"
                + "    - sh: \"echo env-file=$(cat env.txt)\"\n"
                + "    - template: greet\n      who: tpl-world\n      where: tpl-dir\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatusSuccess(run);
        assertLog(run, "hi env-world");
        assertLog(run, "env-file=env-world");
        assertLog(run, "hello tpl-world");
        assertLog(run, "tpl-dir=tpl-world");
    }

    @Test
    void genericStepRejectsUnknownStepName() throws Exception {
        WorkflowRun run = run("build:\n  steps:\n    - step: { name: noSuchStep, args: x }\n", "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Unknown pipeline step 'noSuchStep' in stage 'build'");
    }

    @Test
    void genericStepRejectsBlockOnStepWithoutOne() throws Exception {
        String yaml = "build:\n  steps:\n    - step:\n        name: echo\n        args: x\n        block:\n"
                + "          - sh: \"echo should-not-run\"\n";
        WorkflowRun run = run(yaml, "build");
        j.assertBuildStatus(Result.FAILURE, run);
        assertLog(run, "Pipeline step 'echo' does not take a block, but 'block' is set in stage 'build'");
        assertFalse(JenkinsRule.getLog(run).contains("should-not-run"));
    }

    @Test
    void genericStepRejectsBadShapes() throws Exception {
        WorkflowRun noName = run("build:\n  steps:\n    - step: { args: x }\n", "build");
        j.assertBuildStatus(Result.FAILURE, noName);
        assertLog(noName, "step requires 'name'");

        WorkflowRun badKey = run("build:\n  steps:\n    - step: { name: echo, bogus: 1 }\n", "build");
        j.assertBuildStatus(Result.FAILURE, badKey);
        assertLog(badKey, "Unknown step option 'bogus'");

        WorkflowRun listArgs = run("build:\n  steps:\n    - step: { name: echo, args: [a, b] }\n", "build");
        j.assertBuildStatus(Result.FAILURE, listArgs);
        assertLog(listArgs, "'args' must be a scalar or a map");
    }

    @Test
    void runOutsideNodeFailsBecauseYamlCannotBeRead() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node { writeFile file: 'Jenkins.yml', text: 'build:\\n  steps:\\n    - sh: \"true\"\\n' }\n"
                        + "stagefy.run('Jenkins.yml', 'build')\n",
                true));
        WorkflowRun run = j.assertBuildStatus(Result.FAILURE, job.scheduleBuild2(0).get());
        assertLog(run, "Required context class hudson.FilePath is missing");
    }

    @Test
    void setenvWithoutEnvKeyIsNoop() throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node {\nwriteFile file: 'Jenkins.yml', text: '''build:\n  steps:\n    - sh: \"true\"\n'''\n"
                        + "stagefy.setenv('Jenkins.yml')\n}",
                true));
        j.assertBuildStatusSuccess(job.scheduleBuild2(0).get());
    }
}

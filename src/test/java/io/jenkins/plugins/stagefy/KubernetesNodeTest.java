package io.jenkins.plugins.stagefy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import hudson.Functions;
import hudson.model.Executor;
import hudson.model.Queue;
import hudson.model.Result;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.csanchez.jenkins.plugins.kubernetes.KubernetesCloud;
import org.csanchez.jenkins.plugins.kubernetes.PodTemplate;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/**
 * {@code node: { kubernetes: ... }} on {@code steps} and {@code stages} stages. Most tests replace the Kubernetes
 * plugin's {@code podTemplate} and {@code container} steps with script methods that log their arguments and run the
 * body on the built-in node, so no cluster is needed; one test runs the real {@code podTemplate} step.
 */
@WithJenkins
class KubernetesNodeTest {

    /** Script methods shadow the steps of the same name; the fake pod is the built-in node. */
    private static final String FAKE_KUBERNETES =
            "def podTemplate(Map args, Closure body) {\n"
                    + "  echo \"podTemplate inheritFrom=${args.inheritFrom} yaml=${args.yaml} args=${args.size()}\"\n"
                    + "  withEnv(['POD_LABEL=built-in']) { body() }\n"
                    + "}\n"
                    + "def container(String name, Closure body) {\n"
                    + "  echo \"container ${name}\"\n"
                    + "  body()\n"
                    + "}\n";

    private static final String POD = "  node:\n    kubernetes:\n      inheritFrom: maven\n"
            + "      defaultContainer: maven\n"
            + "      yaml: |\n        spec:\n          containers:\n          - name: maven\n";

    private JenkinsRule j;

    @BeforeEach
    void setUp(JenkinsRule rule) {
        j = rule;
        assumeFalse(Functions.isWindows(), "tests rely on a POSIX shell");
    }

    private WorkflowJob job(String prelude, String yaml, String stage) throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                prelude + "node {\nwriteFile file: 'Jenkins.yml', text: '''" + yaml + "'''\n"
                        + "stagefy.run('Jenkins.yml', '" + stage + "')\n}",
                true));
        return job;
    }

    private WorkflowRun runInFakePod(String yaml, String stage) throws Exception {
        return job(FAKE_KUBERNETES, yaml, stage).scheduleBuild2(0).get();
    }

    private static int count(String log, String text) {
        return log.split(Pattern.quote(text), -1).length - 1;
    }

    @Test
    void stepsRunInsideThePodAndTheDefaultContainer() throws Exception {
        String yaml = "build:\n" + POD + "  env:\n    COLOR: blue\n"
                + "  steps:\n    - sh: \"echo on=$NODE_NAME color=$COLOR\"\n";
        WorkflowRun run = runInFakePod(yaml, "build");
        j.assertBuildStatusSuccess(run);
        String log = JenkinsRule.getLog(run);

        int pod = log.indexOf("podTemplate inheritFrom=maven yaml=spec:");
        int container = log.indexOf("container maven");
        int step = log.indexOf("on=built-in color=blue");
        assertTrue(pod >= 0 && container > pod && step > container, log);
        assertTrue(log.contains("- name: maven"), "the pod yaml is passed through as is");
        assertTrue(log.contains("args=2"), "defaultContainer is not a podTemplate argument");
    }

    @Test
    void withoutDefaultContainerTheStepsRunInThePodItself() throws Exception {
        String yaml = "build:\n  node:\n    kubernetes:\n      inheritFrom: maven\n"
                + "  steps:\n    - sh: \"echo on=$NODE_NAME\"\n";
        WorkflowRun run = runInFakePod(yaml, "build");
        j.assertBuildStatusSuccess(run);
        String log = JenkinsRule.getLog(run);

        assertTrue(log.contains("podTemplate inheritFrom=maven yaml=null args=1"), log);
        assertTrue(log.contains("on=built-in"), log);
        assertFalse(log.contains("container "), log);
    }

    @Test
    void emptyKubernetesMapAsksForADefaultPod() throws Exception {
        WorkflowRun run = runInFakePod("build:\n  node:\n    kubernetes: {}\n  steps:\n    - sh: \"echo ran\"\n", "build");
        j.assertBuildStatusSuccess(run);
        assertTrue(JenkinsRule.getLog(run).contains("podTemplate inheritFrom=null yaml=null args=0"));
    }

    @Test
    void childrenOfAStagesStageShareOnePod() throws Exception {
        String yaml = "top:\n" + POD + "  stages:\n    - a\n    - b\n"
                + "a:\n  steps:\n    - sh: \"echo from-a > shared.txt && echo ws-a=$WORKSPACE\"\n"
                + "b:\n  steps:\n    - sh: \"cat shared.txt && echo ws-b=$WORKSPACE\"\n";
        WorkflowRun run = runInFakePod(yaml, "top");
        j.assertBuildStatusSuccess(run);
        String log = JenkinsRule.getLog(run);

        assertEquals(1, count(log, "podTemplate inheritFrom="), log);
        assertEquals(1, count(log, "container maven"), log);
        assertTrue(log.contains("from-a"), log);
        assertEquals(workspace(log, "ws-a="), workspace(log, "ws-b="), "one workspace for both children");
    }

    private static String workspace(String log, String prefix) {
        Matcher m = Pattern.compile(Pattern.quote(prefix) + "(\\S+)").matcher(log);
        assertTrue(m.find(), "no " + prefix + " in " + log);
        return m.group(1);
    }

    @Test
    void noPodIsRequestedWhenWhenIsFalse() throws Exception {
        String yaml = "top:\n  when: \"false\"\n" + POD + "  stages:\n    - a\n"
                + "a:\n  steps:\n    - sh: \"echo should-not-run\"\n"
                + "solo:\n  when: false\n" + POD + "  steps:\n    - sh: \"echo should-not-run\"\n";
        for (String stage : Arrays.asList("top", "solo")) {
            WorkflowRun run = runInFakePod(yaml, stage);
            j.assertBuildStatusSuccess(run);
            String log = JenkinsRule.getLog(run);
            assertFalse(log.contains("podTemplate "), stage + ": " + log);
            assertFalse(log.contains("should-not-run"), stage + ": " + log);
        }
    }

    @Test
    void labelStringStillUsesAPlainNode() throws Exception {
        WorkflowRun run = runInFakePod("build:\n  node: built-in\n  steps:\n    - sh: \"echo ws=$WORKSPACE\"\n", "build");
        j.assertBuildStatusSuccess(run);
        String log = JenkinsRule.getLog(run);
        assertFalse(log.contains("podTemplate "), log);
        assertTrue(log.contains("@2"), log);
    }

    @Test
    void invalidNodeValuesFailClearly() throws Exception {
        String[][] cases = {
            {"  node:\n    docker:\n      image: maven\n", "node: unknown key 'docker'; a node map supports only 'kubernetes'"},
            {
                "  node:\n    kubernetes:\n      image: maven\n",
                "node.kubernetes: unknown key 'image'; supported keys are inheritFrom, yaml, defaultContainer"
            },
            {"  node:\n    kubernetes: maven\n", "node.kubernetes must be a map with inheritFrom, yaml, defaultContainer"},
            {"  node:\n    - a\n    - b\n", "node must be a label or a map with a 'kubernetes' key, got a list"},
        };
        for (String[] c : cases) {
            WorkflowRun run = runInFakePod("build:\n" + c[0] + "  steps:\n    - sh: \"echo should-not-run\"\n", "build");
            j.assertBuildStatus(Result.FAILURE, run);
            String log = JenkinsRule.getLog(run);
            assertTrue(log.contains(c[1]), "expected <" + c[1] + "> in " + log);
            assertFalse(log.contains("should-not-run"), log);
            assertFalse(log.contains("podTemplate "), log);
        }
    }

    /**
     * The real {@code podTemplate} step: the build asks the cloud for an agent with the pod's label, and the pod
     * template behind that label carries the YAML's {@code inheritFrom} and {@code yaml}. Nothing listens on the
     * cloud's server URL, so no pod is created and the build is stopped while it waits.
     */
    @Test
    void realPodTemplateStepGetsTheSpec() throws Exception {
        KubernetesCloud cloud = new KubernetesCloud("kubernetes");
        cloud.setServerUrl("https://127.0.0.1:1");
        PodTemplate maven = new PodTemplate();
        maven.setName("maven");
        cloud.addTemplate(maven);
        j.jenkins.clouds.add(cloud);

        WorkflowJob job = job("", "build:\n" + POD + "  steps:\n    - sh: \"echo should-not-run\"\n", "build");
        WorkflowRun run = job.scheduleBuild2(0).waitForStart();

        Queue.Item item = null;
        for (int i = 0; i < 600 && item == null; i++) {
            for (Queue.Item it : j.jenkins.getQueue().getItems()) {
                if (it.getAssignedLabel() != null && !"built-in".equals(it.getAssignedLabel().getName())) {
                    item = it;
                }
            }
            if (item == null) Thread.sleep(100);
        }
        assertNotNull(item, "the build should wait for a pod agent");
        String label = item.getAssignedLabel().getName();

        PodTemplate pod = cloud.getAllTemplates().stream()
                .filter(t -> label.equals(t.getLabel()))
                .findFirst()
                .orElse(null);
        assertNotNull(pod, "a pod template for label " + label);
        assertEquals("maven", pod.getInheritFrom());
        assertTrue(pod.getYaml().contains("- name: maven"), pod.getYaml());

        Executor executor = run.getExecutor();
        assertNotNull(executor);
        executor.interrupt();
        j.waitForCompletion(run);
        assertFalse(JenkinsRule.getLog(run).contains("should-not-run"));
    }
}

package io.jenkins.plugins.stagefy;

import static org.junit.jupiter.api.Assertions.assertNull;

import hudson.model.Result;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.RealJenkinsExtension;

/** {@code node: { kubernetes: ... }} on a Jenkins without the Kubernetes plugin, which Stagefy does not depend on. */
class KubernetesPluginMissingTest {

    @RegisterExtension
    private final RealJenkinsExtension rr =
            new RealJenkinsExtension().omitPlugins("kubernetes").javaOptions("-Xmx512m");

    @Test
    void kubernetesNodeFailsWithAClearMessage() throws Throwable {
        rr.then(KubernetesPluginMissingTest::kubernetesNodeFails);
    }

    private static void kubernetesNodeFails(JenkinsRule r) throws Throwable {
        assertNull(r.jenkins.getPlugin("kubernetes"), "the Kubernetes plugin should not be installed");
        WorkflowJob job = r.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node {\nwriteFile file: 'Jenkins.yml', text: '''"
                        + "skipped:\n  when: false\n  node:\n    kubernetes:\n      inheritFrom: maven\n"
                        + "  steps:\n    - step: { name: echo, args: skipped-did-not-run }\n"
                        + "build:\n  node:\n    kubernetes:\n      inheritFrom: maven\n"
                        + "  steps:\n    - step: { name: echo, args: build-did-not-run }\n'''\n"
                        + "stagefy.run('Jenkins.yml', 'skipped')\n"
                        + "echo 'skipped stage needs no plugin'\n"
                        + "stagefy.run('Jenkins.yml', 'build')\n}",
                true));
        WorkflowRun run = r.buildAndAssertStatus(Result.FAILURE, job);
        r.assertLogContains("skipped stage needs no plugin", run);
        r.assertLogContains(
                "node.kubernetes needs the Kubernetes plugin (kubernetes); install it, or use a node label", run);
        r.assertLogNotContains("did-not-run", run);
    }
}

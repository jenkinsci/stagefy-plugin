package io.jenkins.plugins.stagefy.util

/**
 * Wraps a stage body in the agent given by the YAML {@code node} key: a label runs it in {@code node(label)}, and a
 * {@code kubernetes} map runs it in a pod through the Kubernetes plugin's {@code podTemplate}.
 */
class NodeWrapper {
    static final List KUBERNETES_KEYS = ["inheritFrom", "yaml", "defaultContainer"]

    /** Returns {@code content} unchanged when {@code nodeData} is null, otherwise a closure running it on that agent. */
    static Closure wrap(def jenkins, Closure content, Object nodeData) {
        if (nodeData == null) return content
        def cur = content
        if (nodeData instanceof Map) return wrapKubernetes(jenkins, cur, (Map) nodeData)
        if (nodeData instanceof List) {
            jenkins.error("node must be a label or a map with a 'kubernetes' key, got a list: ${nodeData}")
        }
        return { jenkins.node(nodeData.toString(), cur) }
    }

    /**
     * Runs {@code content} as {@code podTemplate(...) { node(POD_LABEL) { container(defaultContainer) { content } } }},
     * leaving out {@code container} when no {@code defaultContainer} is given.
     */
    private static Closure wrapKubernetes(def jenkins, Closure content, Map nodeData) {
        for (key in nodeData.keySet()) {
            if (key != "kubernetes") {
                jenkins.error("node: unknown key '${key}'; a node map supports only 'kubernetes'")
            }
        }
        def spec = nodeData.get("kubernetes")
        if (!(spec instanceof Map)) {
            jenkins.error("node.kubernetes must be a map with ${KUBERNETES_KEYS.join(', ')} (use {} for a default pod), got: ${spec}")
        }
        Map args = [:]
        String container = null
        for (e in ((Map) spec).entrySet()) {
            if (!KUBERNETES_KEYS.contains(e.key)) {
                jenkins.error("node.kubernetes: unknown key '${e.key}'; supported keys are ${KUBERNETES_KEYS.join(', ')}")
            }
            if (e.value == null) continue
            if (e.key == "defaultContainer") {
                container = e.value.toString()
            } else {
                args.put(e.key, e.value.toString())
            }
        }
        def cur = content
        def inContainer = container == null ? cur : { jenkins.container(container, cur) }
        return {
            // checked when the stage runs, so a stage skipped by `when` needs no plugin
            if (jenkins.stepTakesBlock("podTemplate") == null) {
                jenkins.error("node.kubernetes needs the Kubernetes plugin (kubernetes); install it, or use a node label")
            }
            jenkins.podTemplate(args) {
                jenkins.node((String) jenkins.getEnv("POD_LABEL"), inContainer)
            }
        }
    }
}

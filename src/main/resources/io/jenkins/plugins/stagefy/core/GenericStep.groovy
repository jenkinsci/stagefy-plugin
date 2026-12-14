package io.jenkins.plugins.stagefy.core

import io.jenkins.plugins.stagefy.util.EnvResolver

/**
 * Step for YAML key {@code step}: calls any registered Pipeline step by {@code name}. {@code args} is a scalar or a
 * map, passed with its YAML types; {@code block} is an optional list of steps run as the step's body.
 */
class GenericStep extends Step {
    private static final List<String> OPTIONS = ["name", "args", "block"]

    GenericStep(Map raw, def jenkins, Stage stage) {
        super(raw, jenkins, stage)
    }

    void run() {
        def value = raw.get("step")
        if (!(value instanceof Map)) {
            jenkins.error("step needs a map with 'name' in stage '${stage.stagename}'")
        }
        Map spec = (Map) value
        for (def key in spec.keySet()) {
            if (!OPTIONS.contains(key)) {
                jenkins.error("Unknown step option '${key}' in stage '${stage.stagename}'")
            }
        }
        def name = spec.get("name")
        if (!(name instanceof String) || ((String) name).isEmpty()) {
            jenkins.error("step requires 'name' in stage '${stage.stagename}'")
        }
        Boolean takesBlock = jenkins.stepTakesBlock((String) name)
        if (takesBlock == null) {
            jenkins.error("Unknown pipeline step '${name}' in stage '${stage.stagename}'")
        }
        def args = spec.get("args")
        if (args instanceof List) {
            jenkins.error("step '${name}': 'args' must be a scalar or a map in stage '${stage.stagename}'")
        }
        def block = spec.get("block")
        if (block != null && !(block instanceof List)) {
            jenkins.error("step '${name}': 'block' must be a list of steps in stage '${stage.stagename}'")
        }
        if (block != null && !takesBlock) {
            jenkins.error("Pipeline step '${name}' does not take a block, but 'block' is set in stage '${stage.stagename}'")
        }
        Closure body = null
        if (block != null) {
            List steps = stage.resolveStepList((List) block)
            body = { stage.executeResolvedSteps(steps) }
        }
        jenkins.invokeStep((String) name, resolveEnv(args), args != null, body)
    }

    /** Replaces {@code ${env.NAME}} in every string of {@code value}, nested maps included, with the variable's value. */
    private def resolveEnv(def value) {
        if (value instanceof String) {
            String text = (String) value
            for (entry in EnvResolver.extractEnvKeys(text)) {
                def envValue = jenkins.getEnv((String) entry.get("key"))
                if (envValue != null) text = text.replace((String) entry.get("full"), envValue.toString())
            }
            return text
        }
        if (value instanceof Map) {
            Map resolved = new LinkedHashMap()
            for (entry in ((Map) value).entrySet()) {
                resolved.put(entry.key, resolveEnv(entry.value))
            }
            return resolved
        }
        if (value instanceof List) {
            List resolved = []
            for (each in (List) value) {
                resolved.add(resolveEnv(each))
            }
            return resolved
        }
        return value
    }
}

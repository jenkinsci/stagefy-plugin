package io.jenkins.plugins.stagefy.util

/** Substitutes template arguments ({@code {arg}} placeholders) into step values. */
class TemplateResolver implements Serializable {
    /** Replaces {@code {key}} with binding values, repeating up to 5 passes so values may contain placeholders; null in, null out. */
    static String substituteBindings(String text, Map bindings) {
        if (text == null) return null
        def result = text
        for (int depth = 0; depth < 5; depth++) {
            def prev = result
            for (entry in bindings.entrySet()) {
                result = result.replace("{${entry.key}}", entry.value.toString())
            }
            if (result == prev) return result
        }
        return result
    }
    /** Substitutes bindings into every String of {@code value}, inside nested maps and lists too; other values are kept as-is. */
    static def substituteDeep(def value, Map bindings) {
        if (value instanceof String) return substituteBindings((String) value, bindings)
        if (value instanceof Map) {
            Map resolved = new LinkedHashMap()
            for (entry in ((Map) value).entrySet()) {
                resolved.put(entry.key, substituteDeep(entry.value, bindings))
            }
            return resolved
        }
        if (value instanceof List) {
            List resolved = []
            for (each in (List) value) {
                resolved.add(substituteDeep(each, bindings))
            }
            return resolved
        }
        return value
    }

    /**
     * Returns copies of the step maps with String values substituted; other values are kept as-is, except under a
     * {@code step} key, whose {@code args} and {@code block} are substituted all the way down.
     */
    static List resolveStepsWithBindings(List steps, Map bindings) {
        def resolved = []
        for (step in steps) {
            def resolvedStep = [:]
            for (entry in step.entrySet()) {
                if (entry.value instanceof String) {
                    resolvedStep[entry.key] = substituteBindings((String) entry.value, bindings)
                } else if ("step".equals(entry.key)) {
                    resolvedStep[entry.key] = substituteDeep(entry.value, bindings)
                } else {
                    resolvedStep[entry.key] = entry.value
                }
            }
            resolved.add(resolvedStep)
        }
        return resolved
    }
}

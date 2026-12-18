# Stagefy Jenkins Plugin

[한국어](README.ko.md)

> Contributions are welcome — see the [Contributing guide](CONTRIBUTING.md).

Stagefy lets you define pipeline **stages** in YAML and reuse them across pipelines. It adds a global `stagefy` variable that you call from a Jenkinsfile, so stage definitions live in plain YAML files and are shared through `use`, `template` and `iterated` directives.

Because the stage logic ships inside the plugin, Jenkinsfiles only call `stagefy.run(...)`; no custom shared-library code needs Script Security approval.

## Relationship to pipeline-as-yaml

[pipeline-as-yaml](https://plugins.jenkins.io/pipeline-as-yaml/) defines a whole pipeline in YAML. Stagefy does not replace it, it complements it: Stagefy focuses on reusing YAML at the **stage level** (`use`, `template`, `iterated`).

## Usage

```groovy
// Jenkinsfile
pipeline {
    agent any
    stages {
        stage('Build') {
            steps {
                script {
                    stagefy.run('Jenkins.yml', 'build')
                }
            }
        }
    }
}
```

```yaml
# Jenkins.yml
build:
  steps:
    - sh: "make build"
    - sh: "make test"
```

`stagefy.run(file, stage)` reads the YAML file from the workspace and runs the named stage inside a `stage(...)` block. In declarative pipelines the equivalent `stagefy file: 'Jenkins.yml', stage: 'build'` works directly in `steps {}` without a `script {}` block.

`stagefy.setenv(file)` exports the top-level `env:` map of a YAML file to the build environment (`env` is a reserved key, not a stage). The variables stay set for the rest of the build.

```yaml
# Jenkins.yml
env:
  REGISTRY: registry.example.com
```

```groovy
script { stagefy.setenv('Jenkins.yml') }
```

## YAML reference

A stage is a top-level key in the YAML file. Its kind is decided by one of these keys:

| Key | Meaning |
|-----|---------|
| `steps` | Run a list of steps in order |
| `stages` | Run other stages sequentially |
| `parallels` | Run other stages in parallel |
| `template` | Declares a reusable template (cannot be run directly) |

`when` (a boolean such as `false`, or a Groovy expression string; the stage is skipped when false) is accepted on every stage kind. `node` (a label to run on, or a `kubernetes` pod spec, see [Agents and nodes](#agents-and-nodes)) is accepted on `steps` and `stages` stages; on a `stages` stage all children share one executor and workspace. `env` (map of environment variables) is accepted on `steps` stages only. `parallels` has no `node`: give each child `steps` stage its own `node` to run branches on different agents. A `node` on a child nests inside the parent's (an extra executor and a fresh workspace, no de-duplication).

### Steps

| Step | Description |
|------|-------------|
| `sh: "cmd"` | Run a shell command. `${env.VAR}` is substituted from the build environment; plain names are passed as shell variable references (`${VAR}`), so values are never interpreted as shell code. |
| `bat: "cmd"` / `powershell: "cmd"` / `pwsh: "cmd"` | Run a command with the `bat` / `powershell` / `pwsh` step. `${env.VAR}` becomes `%VAR%` (bat) or `$env:VAR` (PowerShell). |
| `script: path` | Load a Groovy file and call its `main()` |
| `evaluate: expr` | Evaluate a Groovy expression |
| `setEnvFromFile: file` | Read the `env:` map of a YAML file into the build environment |
| `stash: name` or `stash: { name, includes, excludes, allowEmpty, useDefaultExcludes }` | Stash files with the pipeline `stash` step (`name` is required) |
| `unstash: name` | Restore a stash by its exact name (no patterns); use it to move files between nodes |
| `use: Stage from file.yml` | Run a stage defined in another file; add `makeStage: false` to skip the wrapping `stage(...)` |
| `step: { name, args, block }` | Call any registered Pipeline step by name (see [Any Pipeline step](#any-pipeline-step)) |
| `template: name` | Expand a template, passing arguments as sibling keys |
| `iterated:` | Expand a template once per item (see below) |

> **Security:** `script`, `evaluate`, `when` and `step` run outside the Script Security sandbox. `step` can call any installed Pipeline step, including ones that read credentials or change Jenkins. Only load YAML files and scripts from sources you trust.
>
> Template arguments (`{name}`) are inlined as text into `sh` steps, just like `${...}` interpolation in a Jenkinsfile. When a value comes from outside (branch names, build parameters, `over: env.VAR`), quote it in the step (`sh: "deploy.sh '{name}'"`) and make sure it cannot contain quotes or shell syntax. `${env.VAR}` is different: it is passed as a shell variable and is never interpreted as code.

#### Any Pipeline step

`step` calls a Pipeline step that has no dedicated directive, through the normal Pipeline DSL:

```yaml
build:
  steps:
    - step:
        name: archiveArtifacts
        args: { artifacts: "dist/*.jar", fingerprint: true }   # a map of named arguments
    - step:
        name: dir
        args: build                                          # a single value
        block:
          - sh: make dist
```

- `name` is required and must be a registered Pipeline step; an unknown name fails the build.
- `args` is optional: one value (`dir`, `timeout`, `echo`) or a map of named arguments. YAML types are kept, so `fingerprint: true` stays a boolean.
- `block` is an optional list of steps run as the step's block. It is only accepted for steps that take one (`dir`, `timeout`, `retry`, ...). It may hold any step, including `template` and `iterated`.
- `${env.VAR}` in `args` strings is replaced with the variable's value, and template arguments (`{name}`) are substituted in `args` and `block`.
- The dedicated directives (`sh`, `stash`, ...) are unchanged.

### Stage composition

```yaml
all:
  stages:
    - build
    - test from common.yml        # stage from another file
    - template: notify            # template used as a stage
      channel: ci
```

Use `parallels:` instead of `stages:` to run the entries in parallel. Stage names must be unique within one block, and circular references are rejected.

### Templates and iteration

```yaml
deploy:
  template:
    arguments: [target]
  steps:
    - sh: "./deploy.sh {target}"

release:
  stages:
    - iterated:
        template: deploy
        over: [dev, staging]      # or: env.TARGETS  (comma-separated)
```

Arguments are referenced as `{name}` inside template steps. `over` may be a list of scalars, a list of maps (each key becomes an argument; an optional `_name` key names the generated stage) or `env.VAR_NAME` holding a comma-separated list. Each item produces a stage named `<template>_<item>`. Templates may only contain steps; they cannot contain `template` or `iterated` themselves.

### Agents and nodes

`stagefy.run` reads the YAML with `readYaml`, so it must be called inside a node, even with `agent none` (otherwise the build fails with `Required context class hudson.FilePath is missing`). See [`examples/09-agents`](examples/09-agents).

- **`agent any` / `agent { label ... }`:** a stage's `node` allocates a *second* executor with a fresh workspace; files of the pipeline agent are not shared. Move files between nodes with `stash` / `unstash` (see the [Steps](#steps) table). Because a second executor is needed, a node with a single executor on the same label can deadlock.
- **`agent none`:** wrap the call in `node('label') { checkout scm; stagefy ... }`, then give stages their own `node` as above.
- **Children of a `stages` stage with `node`** share one executor and workspace; a child's own `node` nests inside it.
- **Cloud agents** work when the cloud plugin provisions them for a label (`node: my-cloud-label`).
- **Kubernetes pods:** with the [Kubernetes plugin](https://plugins.jenkins.io/kubernetes/) installed, `node` also takes a pod spec. Stagefy does not depend on the plugin; without it, a stage with `node.kubernetes` fails with a message naming the plugin.

  ```yaml
  build:
    node:
      kubernetes:
        inheritFrom: maven        # pod template(s) to inherit from
        yaml: |                   # extra pod spec, merged as podTemplate's yaml
          spec:
            containers:
            - name: maven
              image: maven:3.9-eclipse-temurin-21
              command: [sleep]
              args: [infinity]
        defaultContainer: maven   # optional: run the steps in this container
    steps:
      - sh: "mvn -B verify"
  ```

  The stage runs as `podTemplate(inheritFrom: ..., yaml: ...) { node(POD_LABEL) { container('maven') { ... } } }`; without `defaultContainer` the steps run in the pod's agent container. All three keys are optional (`kubernetes: {}` asks for a default pod), and other keys are rejected. On a `stages` stage the children share one pod and workspace. A plain label (`node: linux`) works as before.

## Editor validation

A JSON Schema for the stage YAML is provided at [`schema/stagefy.schema.json`](schema/stagefy.schema.json) (draft-07). It gives completion and flags unknown keys in editors that use the YAML language server.

Reference it with a modeline at the top of a stage file:

```yaml
# yaml-language-server: $schema=https://raw.githubusercontent.com/jenkinsci/stagefy-plugin/main/schema/stagefy.schema.json
build:
  steps:
    - sh: "make build"
```

or map it in VS Code `settings.json` (Red Hat YAML extension):

```json
"yaml.schemas": {
  "./schema/stagefy.schema.json": ["Jenkins.yml", "stages/*.yml"]
}
```

The schema checks structure only; Groovy in `when`, `evaluate` and `script` and cross-file references are not validated.

## Troubleshooting

| Message | Cause |
|---------|-------|
| `Stage 'X' not found in 'file'` | The stage name is not a top-level key of the YAML file, or the file is not in the workspace (checkout first). |
| `Stage 'X' has no 'stages', 'parallels', or 'steps' key` | The stage defines none of the three body keys. |
| `Unknown step directive 'x' in stage 'X'` | A step uses a key other than `sh`, `bat`, `powershell`, `pwsh`, `script`, `setEnvFromFile`, `stash`, `unstash`, `evaluate`, `use`, `template`, `iterated`. |
| `Template 'T' requires argument 'a' ...` | A `template` step or `iterated` item does not supply every declared argument. |
| `Circular Loop Execution ...` | Stages reference each other in a cycle. |
| `Template stage 'T' cannot be executed directly` | Templates can only be used through `template` or `iterated`. |

Each YAML file is parsed once per build and cached. Files generated during the build are read on first use, but do not modify a file after it has been read: the change is not picked up.

## Requirements

| Item | Version |
|------|---------|
| Plugins | `workflow-cps`, `workflow-step-api`, `pipeline-stage-step`, `pipeline-utility-steps` |

## Building

```bash
mvn clean verify          # build, run tests and static analysis
mvn hpi:run               # start a development Jenkins with the plugin
```

The built plugin is `target/stagefy.hpi`.

## Documentation

- [Installation guide](install.md)
- [Deployment guide](deploy.md)
- [Examples](examples/README.md)
- [Editor validation (JSON Schema)](#editor-validation)
- [Contributing guide](CONTRIBUTING.md)
- [Changelog](CHANGELOG.md)

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) and record notable changes in [CHANGELOG.md](CHANGELOG.md).

## License

Licensed under the [MIT License](LICENSE).

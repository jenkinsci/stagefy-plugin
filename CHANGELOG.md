# Changelog

[한국어](CHANGELOG.ko.md)

Notable changes to this project. Versions are published through the CD workflow; entries are grouped under *Unreleased* until a release is cut.

## Unreleased

### Breaking
- Removed the `modules` key on `steps` stages (environment-modules loading). Run `module load ...` inside an `sh` step instead.

### Security
- `${env.VAR}` in `sh` steps is passed as a shell variable reference, so values are never interpreted as shell code.
- Documented that `script`, `evaluate` and `when` run Groovy outside the Script Security sandbox.
- Documented that template arguments (`{arg}`) are inlined into `sh` steps, like `${...}` in a Jenkinsfile.

### Added
- `node` also takes a Kubernetes pod spec (`node: { kubernetes: { inheritFrom, yaml, defaultContainer } }`) on `steps` and `stages` stages, run through the Kubernetes plugin's `podTemplate` and `container` steps; the plugin stays optional.
- `bat`, `powershell` and `pwsh` step directives; `${env.VAR}` becomes `%VAR%` / `$env:VAR`.
- Step-style call `stagefy file: ..., stage: ...`, usable in declarative `steps {}` without `script {}`.
- JSON Schema for the stage YAML at `schema/stagefy.schema.json`, with an *Editor validation* section in the README.

- `examples/` now has nine runnable examples (basic, composition, reuse, templates, iterated, conditional, windows, advanced, agents) with an index; replaces `examples/Jenkinsfile.demo` and the root `test-pipeline.yml`.
- README section *Agents and nodes* and example `09-agents` documenting `agent none` / `agent any`, per-stage `node` and stash/unstash.
- `node` is now accepted on `stages` stages; all children share one executor and workspace (shared `NodeWrapper` helper).
- `stash` step directive (`stash: name` or an options map) delegating to the pipeline `stash` step.
- `unstash` step directive (`unstash: name`, exact stash name) delegating to the pipeline `unstash` step.
- `step` directive (`step: { name, args, block }`) calling any registered Pipeline step: scalar or map `args` with YAML types kept, an optional `block` for steps that take one, `${env.VAR}` and `{arg}` substitution, and clear errors for an unknown step or a `block` the step cannot take.

### Fixed
- Unquoted YAML booleans (`when: false`, `when: true`) are honoured; only strings are passed to `evaluate`. Other types fail with a clear error.
- Stage enter/exit no longer writes to the Jenkins system log; it only prints to the build console.
- `workflow-basic-steps` and `workflow-durable-task-step` are now compile-scope dependencies (the `sh` and `node` steps are used directly).
- Stage names containing `from` (e.g. `deploy_from_s3`) are no longer split as `name from file` references.
- `error()` always throws, so validators cannot continue with null data.

### Changed
- Each YAML file is parsed once per build and cached. Do not modify a YAML file after it has been read; the change is not picked up.
- Stage ENTER/EXIT messages are written to the build console.
- Internal: template/iterated entry resolution is shared by `stages`, `parallels` and `steps` stages instead of being duplicated (no behavior change).

## Earlier
- Initial plugin: migrated from the shared-library implementation, with Jenkins hosting, CD and security-scan setup.

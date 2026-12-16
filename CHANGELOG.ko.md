# Changelog

[English](CHANGELOG.md)

이 프로젝트의 주요 변경 사항. 버전은 CD 워크플로를 통해 배포되며, 릴리스가 만들어지기 전까지 항목은 *Unreleased* 아래에 모은다.

## Unreleased

### Breaking
- `steps` 스테이지의 `modules` 키(environment-modules 로딩)를 제거했다. 대신 `sh` 스텝 안에서 `module load ...`를 실행한다.

### Security
- `sh` 스텝의 `${env.VAR}`는 셸 변수 참조로 전달되므로 값이 셸 코드로 해석되지 않는다.
- `script`, `evaluate`, `when`이 Script Security 샌드박스 밖에서 Groovy를 실행한다는 점을 문서화했다.
- 템플릿 인자(`{arg}`)가 Jenkinsfile의 `${...}`처럼 `sh` 스텝에 그대로 삽입된다는 점을 문서화했다.

### Added
- `steps`와 `stages` 스테이지의 `node`에 Kubernetes pod 스펙(`node: { kubernetes: { inheritFrom, yaml, defaultContainer } }`)을 줄 수 있다. Kubernetes 플러그인의 `podTemplate`과 `container` 스텝으로 실행되며, 플러그인은 선택 사항이다.
- `bat`, `powershell`, `pwsh` 스텝 지시어를 추가했다. `${env.VAR}`는 `%VAR%` / `$env:VAR`로 전달된다.
- `script {}` 없이 선언형 `steps {}`에서 쓸 수 있는 `stagefy file: ..., stage: ...` 호출을 추가했다.
- 스테이지 YAML용 JSON Schema(`schema/stagefy.schema.json`)와 README의 *Editor validation* 섹션을 추가했다.
- `examples/`에 실행 가능한 예제 9개(basic, composition, reuse, templates, iterated, conditional, windows, advanced, agents)와 인덱스를 추가했다. `examples/Jenkinsfile.demo`와 루트 `test-pipeline.yml`을 대체한다.
- `agent none` / `agent any`, 스테이지별 `node`, stash/unstash를 설명하는 README *Agents and nodes* 섹션과 `09-agents` 예제를 추가했다.

- `stages` 스테이지에서도 `node`를 쓸 수 있다. 모든 자식이 하나의 executor와 workspace를 공유한다 (공용 `NodeWrapper` 헬퍼).
- 파이프라인 `stash` 스텝에 위임하는 `stash` 스텝 지시어(`stash: name` 또는 옵션 맵)를 추가했다.
- 파이프라인 `unstash` 스텝에 위임하는 `unstash` 스텝 지시어(`unstash: name`, 정확한 stash 이름)를 추가했다.
- 등록된 임의의 Pipeline 스텝을 호출하는 `step` 지시어(`step: { name, args, block }`)를 추가했다. 단일 값 또는 맵 `args`(YAML 타입 유지), 블록을 받는 스텝을 위한 선택적 `block`, `${env.VAR}`와 `{arg}` 치환을 지원하며, 알 수 없는 스텝이나 블록을 받지 않는 스텝의 `block`은 명확한 오류로 실패한다.

### Fixed
- 따옴표 없는 YAML 불리언(`when: false`, `when: true`)이 올바르게 처리된다. 문자열만 `evaluate`로 넘기고, 그 외 타입은 명확한 오류로 실패한다.
- 스테이지 진입/종료가 더 이상 Jenkins 시스템 로그에 기록되지 않고 빌드 콘솔에만 출력된다.
- `workflow-basic-steps`, `workflow-durable-task-step`을 compile 스코프 의존성으로 변경했다(`sh`, `node` 스텝을 직접 사용).
- `from`이 포함된 스테이지 이름(예: `deploy_from_s3`)이 더 이상 `name from file` 참조로 분리되지 않는다.
- `error()`가 항상 예외를 던지므로, 검증기가 null 데이터로 계속 진행할 수 없다.

### Changed
- 각 YAML 파일은 빌드당 한 번만 파싱되어 캐시된다. 이미 읽은 YAML 파일은 수정하지 않는다. 수정 내용이 반영되지 않는다.
- 스테이지 ENTER/EXIT 메시지를 빌드 콘솔에 출력한다.
- 내부: template/iterated 항목 해석을 `stages`, `parallels`, `steps` 스테이지가 중복 없이 공유한다 (동작 변경 없음).

## Earlier
- 최초 플러그인: 공유 라이브러리 구현에서 이전했으며, Jenkins 호스팅, CD, 보안 스캔 설정을 포함한다.

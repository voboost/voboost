# Single entry point for the product checkout. Every target runs from the
# product root and only delegates to the owning builds; it contains no
# verification logic of its own. There are exactly nine public targets —
# no check/audit (those stay internal CI duties of verify.yml invoked as
# `npm --prefix tools run check` / `run audit`) and no publication target:
# release publication and the OTA channel are separate, fail-closed CI
# authorities.

GRADLE := tests/gradlew -p tests
NPM := npm
# Keep each build's lock and tools local. Match CI's registry substitution.
NPM_CI := ci --include=dev --ignore-scripts --no-audit --replace-registry-host=always
CARGO := cargo +1.98.0
RELEASE_RUST := --manifest-path release/Cargo.toml
CANDIDATE_RUNNER ?= ./check-candidate
BUILD_SCRIPT ?= ./release/build-local-installer.sh

# `build` is local macOS development packaging only. The full closure
# (including the QNX cluster set) and the macos/windows/linux release
# packages are built by CI (beta1-build.yml) alone.
# AUTHORITY: absolute, mode 0700, outside sources; holds the local test keys.
# OUTPUT: absolute, new, outside sources/build/caches.
AUTHORITY ?=
OUTPUT ?=
WORKSPACE ?= $(abspath ..)

# Candidate checks (test-e2e/test-candidate) take absolute inputs; missing
# requirements fail inside the owning route instead of being invented here.
# SUITE/TESTS select emulator lanes/methods; unset means the full default
# sample, empty is treated as unset. Every operator-supplied value below is
# data, never recipe text: it reaches the executor through the environment
# and is quoted once by the shell, so spaces, quotes, dollar signs and glob
# characters stay literal.
VOYEMU ?=
MACHINE ?=
CANDIDATE ?=
PREVIOUS ?=
PUB ?=
RUSTC_TOOL ?=
CARGO_TOOL ?=
SCENARIO ?=
SUITE ?=
TESTS ?=

# Operator-supplied values are data. A command-line variable beats a plain
# := assignment (GNU make precedence, including 3.81), so each data variable
# is re-captured verbatim with an explicit `override ... := $(value ...)`
# assignment: the value function returns the stored bytes unexpanded, the
# immediate assignment stores them as a simple variable, and the export
# emits those exact bytes. No operator text ever reaches eval or any other
# makefile re-parse, which would also truncate a value at '#'.
# Variables left unset export empty; an unset or empty value simply keeps
# the default run below (the argument is not invented).
override VOYEMU := $(value VOYEMU)
override MACHINE := $(value MACHINE)
override CANDIDATE := $(value CANDIDATE)
override PREVIOUS := $(value PREVIOUS)
override PUB := $(value PUB)
override RUSTC_TOOL := $(value RUSTC_TOOL)
override CARGO_TOOL := $(value CARGO_TOOL)
override SCENARIO := $(value SCENARIO)
override SUITE := $(value SUITE)
override TESTS := $(value TESTS)
export VOYEMU MACHINE CANDIDATE PREVIOUS PUB RUSTC_TOOL CARGO_TOOL SCENARIO SUITE TESTS

# WORKSPACE keeps its trusted computed default ($(abspath ..)): an operator
# value (command line or environment) is captured verbatim the same way, the
# default stays recursive and is computed when it is exported.
ifneq (,$(filter command line environment,$(origin WORKSPACE)))
override WORKSPACE := $(value WORKSPACE)
endif
override AUTHORITY := $(value AUTHORITY)
override OUTPUT := $(value OUTPUT)
export WORKSPACE AUTHORITY OUTPUT
ifneq ($(origin NDK_HOME),undefined)
override NDK_HOME := $(value NDK_HOME)
export NDK_HOME
endif
ifneq ($(origin ANDROID_NDK_HOME),undefined)
override ANDROID_NDK_HOME := $(value ANDROID_NDK_HOME)
export ANDROID_NDK_HOME
endif

.PHONY: init init-native lint lint-fix build test test-e2e test-candidate clean

init: init-native  ## prepare native sources, unit references and all three npm graphs
	node tools/unit-references.ts --init
	$(NPM) --prefix tools $(NPM_CI)
	$(NPM) --prefix src/inject $(NPM_CI)
	$(NPM) --prefix src/installer $(NPM_CI)

# Native-only compatibility entry. Never recurse into LSPlant's private test repos
# or run the component's system package/toolchain installer from the product root.
init-native:
	node tools/release/native-submodules.ts --init

lint:              ## code only, no fixes; no tests, audit or documentation checks
	$(CARGO) fmt $(RELEASE_RUST) -- --check
	$(CARGO) clippy $(RELEASE_RUST) --locked --all-targets -- -D warnings
	cd src/installer && npm run lint:check && npm run format:check && npm run lint:rust
	cd src/agents && ./gradlew --offline lintCpp lintJava
	cd src/app && ./gradlew --offline ktlintCheck spotlessCheck
	cd src/inject && cargo fmt --all -- --check
	cd src/inject && cargo clippy --workspace --all-targets -- -D warnings
	cd src/inject && uncrustify --check -c config/config-uncrustify.cfg \
	  $$(find injector implant -name '*.c' -o -name '*.cpp' -o -name '*.h' -o -name '*.hpp')
	cd src/inject && $(MAKE) lint-analyzer lint-tidy

lint-fix:          ## supported automatic fixes, then the mandatory lint re-check
	$(CARGO) fmt $(RELEASE_RUST)
	cd src/installer && npm run lint && npm run format
	cd src/agents && ./gradlew --offline spotlessApply
	cd src/app && ./gradlew --offline ktlintFormat spotlessApply
	cd src/inject && $(MAKE) lint-fix
	$(MAKE) lint

build:             ## local macOS development package only; releases are CI-only
	@set -eu; \
	  if [ -z "$${WORKSPACE:-}" ] || [ -z "$${AUTHORITY:-}" ] || [ -z "$${OUTPUT:-}" ]; then \
	    echo 'usage: make build WORKSPACE=/abs/parent-of-checkout AUTHORITY=/abs/authority-0700 OUTPUT=/abs/new-output' >&2; \
	    echo 'local packaging is macOS-only; windows/linux packages and publication are CI-only' >&2; \
	    exit 2; \
	  fi; \
	  exec $(BUILD_SCRIPT) "$$WORKSPACE" "$$AUTHORITY" "$$OUTPUT"

test:              ## host unit suites through the tests/ orchestration project
	$(GRADLE) --offline unitTest

test-e2e:          ## Voyemu emulator E2E; macOS and prepared machines only
	@set -eu; \
	  set -- --offline emulatorCheck; \
	  if [ -n "$${VOYEMU:-}" ]; then set -- "$$@" "-Pvoyemu=$$VOYEMU"; fi; \
	  case "$${MACHINE:-}" in /*) set -- "$$@" "-Pmachine=$$MACHINE" ;; ?*) set -- "$$@" "-PmachineName=$$MACHINE" ;; esac; \
	  if [ -n "$${CANDIDATE:-}" ]; then set -- "$$@" "-PcandidateDmg=$$CANDIDATE"; fi; \
	  if [ -n "$${PREVIOUS:-}" ]; then set -- "$$@" "-PpreviousDmg=$$PREVIOUS"; fi; \
	  if [ -n "$${PUB:-}" ]; then set -- "$$@" "-PproductPublicRoot=$$PUB"; fi; \
	  if [ -n "$${RUSTC_TOOL:-}" ]; then set -- "$$@" "-Prustc=$$RUSTC_TOOL"; fi; \
	  if [ -n "$${CARGO_TOOL:-}" ]; then set -- "$$@" "-Pcargo=$$CARGO_TOOL"; fi; \
	  if [ -n "$${SCENARIO:-}" ]; then set -- "$$@" "-Pscenario=$$SCENARIO"; fi; \
	  if [ -n "$${SUITE:-}" ]; then set -- "$$@" "-Psuite=$$SUITE"; fi; \
	  if [ -n "$${TESTS:-}" ]; then set -- "$$@" --tests "$$TESTS"; fi; \
	  set -- "$$@" -PtrustScope=local-input; \
	  exec $(GRADLE) "$$@"

test-candidate:    ## candidate route unitTest -> integrationTestFocused -> emulatorCheck
	@set -eu; \
	  set -- --offline; \
	  if [ -n "$${CANDIDATE:-}" ]; then set -- "$$@" "-PcandidateDmg=$$CANDIDATE"; fi; \
	  if [ -n "$${PREVIOUS:-}" ]; then set -- "$$@" "-PpreviousDmg=$$PREVIOUS"; fi; \
	  if [ -n "$${PUB:-}" ]; then set -- "$$@" "-PproductPublicRoot=$$PUB"; fi; \
	  if [ -n "$${CARGO_TOOL:-}" ]; then set -- "$$@" "-Pcargo=$$CARGO_TOOL"; fi; \
	  if [ -n "$${RUSTC_TOOL:-}" ]; then set -- "$$@" "-Prustc=$$RUSTC_TOOL"; fi; \
	  if [ -n "$${VOYEMU:-}" ]; then set -- "$$@" "-Pvoyemu=$$VOYEMU"; fi; \
	  case "$${MACHINE:-}" in /*) set -- "$$@" "-Pmachine=$$MACHINE" ;; ?*) set -- "$$@" "-PmachineName=$$MACHINE" ;; esac; \
	  if [ -n "$${SCENARIO:-}" ]; then set -- "$$@" "-Pscenario=$$SCENARIO"; fi; \
	  if [ -n "$${SUITE:-}" ]; then set -- "$$@" "-Psuite=$$SUITE"; fi; \
	  if [ -n "$${TESTS:-}" ]; then set -- "$$@" --tests "$$TESTS"; fi; \
	  set -- "$$@" -PtrustScope=local-input; \
	  exec $(CANDIDATE_RUNNER) "$$@"

clean:             ## generated outputs only; shared caches are kept
	rm -rf build/ tests/build/

#!/usr/bin/env bash
# Source from the repository: source scripts/local-env.sh
# Selects project-local tools; does not install, start a VM or change global config.
ce_repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ce_jdk_home=""
for ce_jdk_candidate in "$ce_repo_dir"/.jdks/*/Contents/Home; do
  if [ -x "$ce_jdk_candidate/bin/java" ]; then
    ce_jdk_home="$ce_jdk_candidate"
    break
  fi
done
if [ -z "$ce_jdk_home" ]; then
  echo 'JDK17 is not installed in .jdks; provisioning must finish first.' >&2
  return 2 2>/dev/null || exit 2
fi
export JAVA_HOME="$ce_jdk_home"
export PATH="$JAVA_HOME/bin:$ce_repo_dir/.cache/tools/bin:$PATH"
export MAVEN_USER_HOME="$ce_repo_dir/.cache/maven"
# A short home is necessary for macOS Unix-domain socket path limits.
export LIMA_HOME="${CE_LIMA_HOME:-$HOME/.ce-lima}"
export DOCKER_HOST="unix://$LIMA_HOME/ce-test/sock/docker.sock"
export DOCKER_CONFIG="$ce_repo_dir/.cache/docker"
# Verified rootless ce-test uses the host UID for its guest user. Override if
# deliberately using a different guest daemon. Keep Ryuk enabled.
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE="${CE_GUEST_DOCKER_SOCKET:-/run/user/$(id -u)/docker.sock}"
# Existing docker-java needs the Maven test argument -Dapi.version=1.44 with
# Docker29. This script does not change global JVM options or daemon policy.
export TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1
unset ce_repo_dir ce_jdk_home ce_jdk_candidate

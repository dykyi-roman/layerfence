#!/usr/bin/env bash
# Checks the plugin against a real Deptrac installed by Composer. Needs PHP and Composer.
# Usage: src/test/real-deptrac.sh 4.7
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"

project="$(cd "$(mktemp -d)" && pwd -P)"
trap 'rm -rf "$project" || true' EXIT
cp -R "$here/resources/project/." "$project"
cd "$project"
composer require --dev --no-interaction --no-progress "deptrac/deptrac:~$1.0"
php vendor/bin/deptrac --version

# Git for Windows gives folders names of its own, which other programs do not understand.
if command -v cygpath >/dev/null; then project_path="$(cygpath --mixed --long-name "$project")"; else project_path="$project"; fi

check() {
    "$here/../../gradlew" --project-dir "$here/../.." test --rerun --no-configuration-cache --tests '*RealProjectTest' --console=plain
}

export LAYERFENCE_REAL_COMMAND='php vendor/bin/deptrac'
export LAYERFENCE_REAL_DIRECTORY="$project_path"
export LAYERFENCE_REAL_EXPECTED='9,0,0'
export LAYERFENCE_REAL_FAILURES='
DEPTRAC_NOT_FOUND | | php vendor/bin/no-such-file
CONFIG_NOT_FOUND | absent.yaml | php vendor/bin/deptrac
COMMAND_NOT_FOUND | | no-such-program vendor/bin/deptrac
'
check

# Without the word "php". On Windows this starts the .bat file that Composer puts next to the script.
export LAYERFENCE_REAL_COMMAND='vendor/bin/deptrac' LAYERFENCE_REAL_CONFIGS='deptrac.yaml' LAYERFENCE_REAL_FAILURES=''
check

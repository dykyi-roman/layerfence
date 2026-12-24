#!/usr/bin/env bash
# Checks the plugin against a real Deptrac installed by Composer. Needs PHP and Composer.
# Usage: src/test/real-deptrac.sh 4.7
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"

project="$(cd "$(mktemp -d)" && pwd -P)"
trap 'rm -rf "$project"' EXIT
cp -R "$here/resources/project/." "$project"
cd "$project"
composer require --dev --no-interaction --no-progress "deptrac/deptrac:~$1.0"
php vendor/bin/deptrac --version

export LAYERFENCE_REAL_COMMAND='php vendor/bin/deptrac'
export LAYERFENCE_REAL_DIRECTORY="$project"
export LAYERFENCE_REAL_EXPECTED='9,0,0'
export LAYERFENCE_REAL_FAILURES='
DEPTRAC_NOT_FOUND | | php vendor/bin/no-such-file
CONFIG_NOT_FOUND | absent.yaml | php vendor/bin/deptrac
COMMAND_NOT_FOUND | | no-such-program vendor/bin/deptrac
'
"$here/../../gradlew" --project-dir "$here/../.." test --rerun --no-configuration-cache --tests '*RealProjectTest' --console=plain

#!/usr/bin/env bash
# Registra o runner na primeira subida (precisa de RUNNER_TOKEN); nas seguintes a configuração está no volume.
set -euo pipefail
cd /home/runner
if [ ! -f .runner ]; then
  : "${RUNNER_TOKEN:?RUNNER_TOKEN ausente: rode deploy/runner/registrar.ps1}"
  ./config.sh --unattended --url "$RUNNER_URL" --token "$RUNNER_TOKEN" \
    --name "$RUNNER_NAME" --labels "$RUNNER_LABELS" --work _work --replace
fi
exec ./run.sh

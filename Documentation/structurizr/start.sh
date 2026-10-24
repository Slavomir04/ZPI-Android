#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if ! docker info >/dev/null 2>&1; then
  echo 'Błąd: Docker Desktop nie działa. Otwórz Docker Desktop i spróbuj ponownie.' >&2
  exit 1
fi
exec docker compose up

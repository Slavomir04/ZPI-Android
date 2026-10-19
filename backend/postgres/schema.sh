#!/usr/bin/env bash
set -euo pipefail

# An existing development database is left unchanged. Schema edits require a fresh volume.
if [[ "$(psql -X -Atc "SELECT to_regclass('app.\"DEVICE\"') IS NOT NULL")" == "t" ]]; then
  echo 'Application schema already exists; initialization skipped.'
  exit 0
fi
psql -X -v ON_ERROR_STOP=1 -f /setup/auth.sql
psql -X -v ON_ERROR_STOP=1 -f /database/baza.sql

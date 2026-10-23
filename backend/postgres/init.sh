#!/usr/bin/env bash
set -euo pipefail

# Docker runs this script only while initializing an empty PostgreSQL volume.
psql -X -U postgres -d postgres -v ON_ERROR_STOP=1 \
  -v auth_password="$AUTH_DB_PASSWORD" -v rest_password="$REST_DB_PASSWORD" \
  -v sync_password="$SYNC_DB_PASSWORD" -v storage_password="$SYNC_STORAGE_PASSWORD" <<'SQL'
CREATE ROLE anon NOLOGIN;
CREATE ROLE authenticated NOLOGIN;
CREATE ROLE service_role NOLOGIN BYPASSRLS;
CREATE ROLE authenticator NOINHERIT LOGIN PASSWORD :'rest_password';
GRANT anon, authenticated, service_role TO authenticator;
CREATE ROLE supabase_auth_admin NOINHERIT LOGIN PASSWORD :'auth_password';
CREATE SCHEMA auth AUTHORIZATION supabase_auth_admin;
ALTER ROLE supabase_auth_admin SET search_path = auth, public;
GRANT USAGE ON SCHEMA auth TO anon, authenticated, service_role;
CREATE ROLE powersync_user LOGIN REPLICATION BYPASSRLS PASSWORD :'sync_password';
CREATE ROLE powersync_storage LOGIN PASSWORD :'storage_password';
CREATE DATABASE powersync OWNER powersync_storage;
SQL

#!/usr/bin/env bash
#
# Build the React console and sync its production bundle into the Spring Boot static dir
# so `mvn package` (or `mvn spring-boot:run`) serves the UI at http://localhost:8080/.
#
# Requires: node + npm. Docker users do not need this — the image builds the frontend itself.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
WEB_DIR="$ROOT_DIR/web"
DEST_DIR="$ROOT_DIR/src/main/resources/static"

cd "$WEB_DIR"
npm install --no-audit --no-fund
npm run build

rm -rf "$DEST_DIR"
mkdir -p "$DEST_DIR"
cp -r "$WEB_DIR/dist/." "$DEST_DIR/"

echo "Frontend bundle copied to $DEST_DIR"
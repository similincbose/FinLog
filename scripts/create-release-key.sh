#!/bin/bash
# Creates FinLog's release signing key, once, and points local.properties at it.
# Asks for a password; nothing is printed or stored in the repository.
set -euo pipefail
cd "$(dirname "$0")/.."
KEY="${KEY_FILE:-$HOME/.android/finlog-release.jks}"
PROPS="${PROPS_FILE:-local.properties}"
KEYTOOL="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}/bin/keytool"

if [ -e "$KEY" ]; then echo "A key already exists at $KEY. Nothing changed."; exit 1; fi
if grep -q '^RELEASE_STORE_' "$PROPS" 2>/dev/null; then echo "$PROPS already names a release key. Nothing changed."; exit 1; fi

read -rsp "New password for the signing key (6+ characters): " PASSWORD; echo
read -rsp "Same password again: " AGAIN; echo
if [ "$PASSWORD" != "$AGAIN" ]; then echo "The passwords don't match. Nothing changed."; exit 1; fi
if [ "${#PASSWORD}" -lt 6 ]; then echo "Too short. Nothing changed."; exit 1; fi
case "$PASSWORD" in *[!A-Za-z0-9._@%+=-]*) echo "Use only letters, digits and . _ @ % + = -. Nothing changed."; exit 1;; esac

export PASSWORD
umask 077
"$KEYTOOL" -genkeypair -keystore "$KEY" -storepass:env PASSWORD -alias finlog \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=FinLog"
printf '\nRELEASE_STORE_FILE=%s\nRELEASE_STORE_PASSWORD=%s\n' "$KEY" "$PASSWORD" >> "$PROPS"
echo "Created $KEY. Back up this file and its password: without them, installed apps can't be updated."

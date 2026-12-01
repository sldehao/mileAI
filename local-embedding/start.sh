#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
exec .venv-embedding/bin/python local-embedding/server.py

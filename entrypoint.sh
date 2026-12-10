#!/bin/sh
# Render injects $PORT; fall back to 8080 locally.
# DB file lives in /tmp so it persists for the container's lifetime.
PORT="${PORT:-8080}"
exec java -cp out slotsync.SlotSyncApp --port "$PORT" --db /tmp/slotsync-db.txt

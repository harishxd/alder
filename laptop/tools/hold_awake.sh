#!/bin/bash
# Keeps the laptop from sleeping until every WhatsApp file is read and named. Laptop-only, no phone messages.
cd "$(dirname "$0")/.." || exit 1
while true; do
  j=$(.venv/bin/python tools/sync_status.py 2>/dev/null) && {
    printf '%s  %s\n' "$(date '+%H:%M')" "$j" > "$HOME/Harish/vault-sync-status.txt"
    python3 -c "import json,sys;d=json.loads(sys.argv[1]);sys.exit(0 if d['not_yet_read']==0 and d['waiting_for_claude']==0 and d['phone_library_items_to_send']==0 else 1)" "$j" && { echo "DONE $j"; exit 0; }
  }
  sleep 120
done

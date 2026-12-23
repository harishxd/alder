#!/bin/bash
# Watches the first big WhatsApp sync and reports progress on the phone (adb) and laptop.
cd "$(dirname "$0")/.." || exit 1
ADB="$HOME/Android/Sdk/platform-tools/adb"; PHONE="${PHONE:-192.168.0.100:41075}"
OUT="$HOME/Harish/vault-sync-status.txt"; done_streak=0
phone_note() { timeout 15 "$ADB" -s "$PHONE" shell cmd notification post -S bigtext -t "'$1'" vaultsync "'$2'" >/dev/null 2>&1 \
  || { timeout 10 "$ADB" connect "$PHONE" >/dev/null 2>&1; timeout 15 "$ADB" -s "$PHONE" shell cmd notification post -S bigtext -t "'$1'" vaultsync "'$2'" >/dev/null 2>&1; }; }
while true; do
  j=$(.venv/bin/python tools/sync_status.py 2>/dev/null) || { sleep 60; continue; }
  read -r docs left wait named total pct send conn <<<"$(python3 -c "import json,sys;d=json.loads(sys.argv[1]);print(d['wa_docs_on_laptop'],d['not_yet_read'],d['waiting_for_claude'],d['renamed_from_whatsapp'],d['library_total'],d['phone_library_complete_pct'],d['phone_library_items_to_send'],d['phone_connected'])" "$j")"
  read_done=$((docs-left))
  msg="Phone to laptop: all $docs WhatsApp docs arrived. Read by laptop: $read_done/$docs. Claude renamed: $named (waiting: $wait). Back on phone: ${pct}% of library ($total docs, $send to send)."
  printf '%s  %s\n' "$(date '+%H:%M')" "$msg" > "$OUT"; echo "$(date '+%H:%M') $msg"
  if [ "$left" -eq 0 ] && [ "$wait" -eq 0 ] && [ "$send" -eq 0 ] && [ "$conn" = "True" ]; then done_streak=$((done_streak+1)); else done_streak=0; fi
  if [ "$done_streak" -ge 2 ]; then
    fin="All done! $named WhatsApp files renamed by Claude and sorted. $total documents are in Vault on your phone and on the laptop."
    phone_note "Vault: sync complete" "$fin"; notify-send -a Vault "Vault: sync complete" "$fin" 2>/dev/null
    printf '%s  DONE: %s\n' "$(date '+%H:%M')" "$fin" > "$OUT"; echo "DONE $fin"; exit 0
  fi
  phone_note "Vault sync: $read_done/$docs read, $named renamed" "$msg"
  sleep 120
done

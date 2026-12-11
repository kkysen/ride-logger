#!/usr/bin/env bash
# Pull the phone's sessions that `data/sessions/` doesn't have yet, then check every pulled file's md5 against the phone.
# Never deletes anything on the phone. Log in `data/work/pull-<date>.log`.
# With session names as arguments, only checks those sessions' md5s, pulling nothing.
set -euo pipefail

phone_dir=/sdcard/RideLogger/sessions
local_dir=data/sessions
log=data/work/pull-$(date +%Y%m%d).log
mkdir -p "$local_dir" data/work

verify_only=0
if [[ $# -gt 0 ]]; then
    new=("$@")
    verify_only=1
else
    # Local sessions by glob, not `ls`: a profile here wraps `ls` in `exa`.
    mapfile -t phone < <(adb shell "ls $phone_dir" | tr -d '\r')
    declare -A local_set
    for d in "$local_dir"/*/; do
        d=${d%/}
        local_set[${d##*/}]=1
    done
    new=()
    for s in "${phone[@]}"; do
        if [[ -z ${local_set[$s]:-} ]]; then
            new+=("$s")
        fi
    done
    echo "${#new[@]} new sessions: ${new[*]}" | tee -a "$log"
    if [[ ${#new[@]} -eq 0 ]]; then
        exit 0
    fi
fi

failed=0
for s in "${new[@]}"; do
    if [[ $verify_only -eq 1 ]]; then
        break
    fi
    echo "== $s $(date +%T)" | tee -a "$log"
    if ! adb pull "$phone_dir/$s" "$local_dir/" >> "$log" 2>&1; then
        echo "FAILED $s" | tee -a "$log"
        failed=1
    fi
done

# Every regular file in a session, including hidden ones and one level of subfolders (`orbits/`).
phone_md5=data/work/pull-md5-phone.txt
local_md5=data/work/pull-md5-local.txt
names="${new[*]}"
adb shell "cd $phone_dir && for s in $names; do for f in \$s/* \$s/.* \$s/*/*; do [ -f \$f ] && md5sum \$f; done; done" \
    | tr -d '\r' | sort -k2 > "$phone_md5"
(cd "$local_dir" && for s in "${new[@]}"; do for f in "$s"/* "$s"/.* "$s"/*/*; do if [[ -f $f ]]; then md5sum "$f"; fi; done; done) \
    | sort -k2 > "$local_md5"
if diff "$phone_md5" "$local_md5" >> "$log"; then
    echo "all $(wc -l < "$local_md5") pulled files match the phone" | tee -a "$log"
else
    echo "md5 MISMATCH; see $log" | tee -a "$log"
    failed=1
fi
exit "$failed"

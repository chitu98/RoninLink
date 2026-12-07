#!/usr/bin/env bash
# Crash-pattern audit (0.22.7, rider 7 Dec 2026: "identify such crashes before reporting").
# Runs in CI before the build; fails when Android-glue code uses a pattern that crashed the app before.
set -u
S=app/src/main/java/dev/roninlink
fail=0
bad() { echo "AUDIT: $1"; echo "$2" | sed 's/^/    /'; fail=1; }

# 1. Sharing a file: only SafeOpen (copies into the shareable folder). 7 Dec: Share crash x3.
out=$(grep -rn 'getUriForFile' $S --include=*.kt | grep -v '/SafeOpen.kt:')
[ -n "$out" ] && bad "getUriForFile outside SafeOpen.kt (use SafeOpen.share)" "$out"

# 2. Opening another screen: only SafeOpen, or the two files that catch failures themselves.
out=$(grep -rn 'startActivity(' $S --include=*.kt | grep -v -E '/(SafeOpen|Actions|WakeActivity)\.kt:')
[ -n "$out" ] && bad "startActivity outside SafeOpen/Actions/WakeActivity (use SafeOpen.open)" "$out"

# 3. Ending the process (settings still being written; 7 Dec: safe mode Open normally looped).
out=$(grep -rn -E 'Runtime\.getRuntime\(\)\.exit|Process\.killProcess|exitProcess\(' $S --include=*.kt)
[ -n "$out" ] && bad "process exit" "$out"

# 4. Long-lived coroutine scopes need an error handler (an error inside closed the whole app).
out=$(grep -rn 'CoroutineScope(SupervisorJob\|CoroutineScope(kotlinx.coroutines.SupervisorJob' $S --include=*.kt | while IFS=: read -r f n rest; do
  sed -n "${n},$((n+2))p" "$f" | grep -q 'CoroutineExceptionHandler' || echo "$f:$n:$rest"
done)
[ -n "$out" ] && bad "CoroutineScope without CoroutineExceptionHandler" "$out"

# 5. Safe mode lives in a file both processes see; never in shared settings.
out=$(grep -rn '"safeMode", true' $S --include=*.kt)
[ -n "$out" ] && bad "safe mode written to shared settings" "$out"

# 6. Bluetooth GATT calls only in RoninBle.kt (guarded there).
out=$(grep -rn -E 'connectGatt\(|writeCharacteristic\(' $S --include=*.kt | grep -v '/RoninBle.kt:')
[ -n "$out" ] && bad "GATT call outside RoninBle.kt" "$out"

# 7. Receivers and Android-started services must catch errors.
for f in $(grep -rl -E ': BroadcastReceiver\(\)|: CompanionDeviceService\(\)|: NotificationListenerService\(\)' $S --include=*.kt); do
  grep -q 'runCatching\|catch (' "$f" || bad "no error handling in $(basename "$f")" "$f"
done

[ $fail -eq 0 ] && echo "AUDIT: ok"
exit $fail

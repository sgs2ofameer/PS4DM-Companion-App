set -u
NS=io.github.sgs2ofameer.ps4companion
PKG=$NS.beta
APK=$(ls PS4DMCompanion-v*.apk | head -1)
mkdir -p shots /tmp/h
curl -sL -o /tmp/old.apk https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/download/v1.1/PS4DMCompanion-v1.1.apk
sudo ip addr add 10.0.2.2/32 dev lo
cat > /tmp/fake.py <<'PY'
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
class H(BaseHTTPRequestHandler):
    def out(s, code, body, ct, extra={}):
        s.send_response(code); s.send_header('Content-Type', ct); s.send_header('Content-Length', len(body))
        for k, v in extra.items(): s.send_header(k, v)
        s.end_headers()
        if s.command != 'HEAD': s.wfile.write(body)
    def do_HEAD(s): s.do_GET()
    def do_GET(s):
        print(s.command, s.path, flush=True)
        if s.path.startswith('/f/'):
            return s.out(200, b'x' * 100000, 'application/zip', {'Content-Disposition': 'attachment; filename=' + s.path[3:]})
        if s.path in ('/site/tool/', '/site/tool'):
            return s.out(200, b'<meta name=viewport content="width=device-width"><h1>TOOL PAGE OK</h1>', 'text/html')
        if s.path == '/site/':
            return s.out(200, b'<meta name=viewport content="width=device-width"><h1>SITE HOME</h1>', 'text/html')
        s.out(404, b'<h1>404 ROOT</h1>', 'text/html')
ThreadingHTTPServer(('0.0.0.0', 8765), H).serve_forever()
PY
python3 -I /tmp/fake.py > shots/fake.log 2>&1 &
PS4DM_TEST_PIN=4321 PS4DM_HOME=/tmp/h ./psdm/build/host/ps4dm_host > shots/ps4dm.log 2>&1 &
trap 'pkill -f ps4dm_host; pkill -f fake.py' EXIT
sleep 60
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 1
adb shell settings put global hide_error_dialogs 1; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null; sleep 20
adb root >/dev/null 2>&1; sleep 5; adb wait-for-device
adb logcat -G 16M; adb logcat -c
fail=0
dump() { adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml | tr '>' '\n' > /tmp/ui.txt; }
ui() { dump; cat /tmp/ui.txt; }
# position of an element in the last dump
at() { grep -E "$1" /tmp/ui.txt | head -1 | sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'; }
in_dump() { grep -qE "$1" /tmp/ui.txt && echo yes || echo no; }
tap() { local p n=0; while [ $n -lt 4 ]; do dump; p=$(at "$1"); [ -n "$p" ] && break; n=$((n+1)); sleep 2; done
  [ -n "$p" ] || { echo "NOTFOUND $1" | tee -a shots/result.txt; shot "missing-$RANDOM"; fail=1; return 1; }; adb shell input tap $p; sleep ${2:-2}; }
id() { echo "resource-id=\"$PKG:id/$1\""; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
shot() { adb exec-out screencap -p > "shots/$1.png"; }
check() { if [ "$2" = "$3" ]; then echo "OK $1" | tee -a shots/result.txt; else echo "FAIL $1: got '$2' want '$3'" | tee -a shots/result.txt; fail=1; fi; }
has() { dump; in_dump "$1"; }
start() { adb shell am start -W -n $PKG/$NS.MainActivity >/dev/null; sleep ${1:-6}; }
visit() { adb shell am start -W -a android.intent.action.VIEW -d "$1" -n $PKG/$NS.MainActivity >/dev/null; sleep ${2:-5}; }
capture() { visit "http://10.0.2.2:8765/f/$1" 1; }
count() { dump; grep -E "$(id linksBadge)" /tmp/ui.txt | sed -nE 's/.* text="([^"]*)".*/\1/p'; }
desc() { dump; grep -E "$(id $1)" /tmp/ui.txt | sed -nE 's/.*content-desc="([^"]*)".*/\1/p'; }
sent() { curl -s --noproxy 127.0.0.1 -u :4321 http://127.0.0.1:8130/api/state | grep -q "$1" && echo yes || echo no; }

# ---- the released app and the test version side by side
adb install -r /tmp/old.apk || exit 1
adb install -r "$APK" || exit 1
check both-installed "$(adb shell pm list packages | tr -d '\r' | grep -c "^package:$NS\(\.beta\)\?$")" 2
start 20
shot 00-first-launch
tap 'text="10.0.2.2"'
tap 'class="android.widget.EditText".*text=""|text="".*class="android.widget.EditText"'
adb shell input text 4321; sleep 2; back
tap 'text="Save"' 6
if [ "$(has 'text="/tmp/h"')" = yes ]; then tap 'text="/tmp/h"'; tap 'text="Save"'; fi

# ---- the top bar
adb shell am force-stop $PKG; start 8
dump; shot 01-home
check no-new-tab-button "$(in_dump "$(id btnNewTab)")" no
check plane-button "$(in_dump "$(id btnLinks)")" yes
check no-badge "$(in_dump "$(id linksBadge)")" no
visit "http://10.0.2.2:8765/site/" 5

# ---- capture: plane flies, badge, bottom bar
adb shell screenrecord --time-limit 6 /sdcard/fly.mp4 & rec=$!
sleep 1
capture Good-Game.zip
wait $rec; adb pull /sdcard/fly.mp4 shots/fly.mp4 >/dev/null
capture Second-Game.zip
dump; shot 02-bar
check bar-name "$(in_dump "text=\"Second-Game.zip\".*$(id captureName)")" yes
check badge "$(grep -E "$(id linksBadge)" /tmp/ui.txt | sed -nE 's/.* text="([^"]*)".*/\1/p')" 2
copy=$(at "$(id captureCopy)"); adb shell input tap $copy
check copied "$(has 'text="Link copied"')" yes
sleep 9
check bar-leaves "$(has "$(id captureName)")" no
check badge-stays "$(count)" 2
tap "$(id btnLinks)"; dump; shot 03-sheet
check sheet-lists "$(in_dump 'text="Good-Game.zip"')" yes
back

# ---- send from the bar
capture Third-Game.zip
tap "$(id captureSend)" 4
tap 'text="/tmp/h.*GB"'
shot 04-send-options
tap 'text="Send to PS4"' 3
if [ "$(has permission_allow_button)" = yes ]; then tap 'permission_allow_button"' 4; fi
sleep 5
check sent-from-bar "$(sent Third-Game)" yes

# ---- name opens the list; close button
capture Fourth-Game.zip
tap "$(id captureName)"
check name-opens-list "$(has "$(id sheetList)")" yes
back
capture Fifth-Game.zip
tap "$(id captureClose)"
check close-button "$(has "$(id captureName)")" no

# ---- favorites keep the page
visit "http://10.0.2.2:8765/site/tool/" 5
tap "$(id btnStar)"
dump; shot 05-add-favorite
check full-address "$(in_dump 'text="http://10.0.2.2:8765/site/tool/"')" yes
tap 'text="Save"' 3
check star-on-page "$(desc btnStar)" "Remove from favorites"
visit "http://10.0.2.2:8765/site/" 5
check star-off-elsewhere "$(desc btnStar)" "Add to favorites"
tap "$(id btnHome)"
dump; shot 06-home-favorite
tap "$(id favTitle)" 6
dump; shot 07-favorite-opens
check favorite-opens-page "$(in_dump 'TOOL PAGE OK')" yes

# ---- new tab from the tabs screen
tap "$(id btnTabs)"; dump; shot 08-tabs
tap "$(id btnSwitcherNew)" 3
check new-tab-works "$(has "$(id tabCount)")" yes
dump; shot 09-new-tab

# ---- no updates for the test version
adb shell am start -W -n $PKG/$NS.SettingsActivity >/dev/null; sleep 3
for i in 1 2 3; do adb shell input swipe 500 1900 500 400 200; sleep 1; done
tap "$(id rowVersion)" 1
check no-update "$(has 'does not update itself')" yes
shot 10-settings; back
check shortcuts-own-package "$(adb shell dumpsys shortcut | grep -c "$PKG/$NS.HistoryActivity" | sed 's/^[1-9].*/yes/')" yes
adb shell dumpsys shortcut | grep -B3 -A12 "$PKG" | head -60 > shots/shortcuts.txt

# ---- Arabic and Portuguese
for L in ar pt-BR; do
  adb shell cmd locale set-app-locales $PKG --locales $L; sleep 6
  adb shell am force-stop $PKG; start 8
  visit "http://10.0.2.2:8765/site/" 5
  capture Game-$L.zip
  shot 11-$L-bar
  sleep 10
  tap "$(id btnLinks)"; shot 12-$L-sheet; back
done

# ---- the launcher shows both apps
adb shell cmd locale set-app-locales $PKG --locales en; sleep 3
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell input swipe 540 2000 540 500 200; sleep 4; shot 13-launcher

adb logcat -d > shots/logcat.txt
if grep -A20 "FATAL EXCEPTION" shots/logcat.txt | grep -q $NS; then echo "FAIL crash" >> shots/result.txt; fail=1; fi
cat shots/result.txt
exit $fail
